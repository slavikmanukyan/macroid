# Architecture

Macroid is a **paired 1:1 companion**: a macOS host and an Android client on the same Tailscale tailnet. This document describes process layout, the pairing sequence, and clipboard sync including loop prevention.

Related: [PROTOCOL.md](../protocol/PROTOCOL.md), [SECURITY.md](SECURITY.md), [TAILSCALE_SETUP.md](TAILSCALE_SETUP.md).

## Process layout

```mermaid
flowchart TB
  subgraph macOS
    App[MacroidApp menu bar]
    Clip[MacroidClipboard]
    Trans[MacroidTransport HTTP/WS]
    Disc[MacroidDiscovery]
    Proto[MacroidProtocol]
    App --> Clip
    App --> Trans
    App --> Disc
    Clip --> Proto
    Trans --> Proto
    Disc --> Proto
  end
  subgraph Android
    UI[Compose UI]
    Svc[ClipboardSyncService]
    AClip[clipboard]
    ATrans[transport]
    ADisc[discovery]
    AProto[protocol]
    UI --> Svc
    Svc --> AClip
    Svc --> ATrans
    UI --> ADisc
    AClip --> AProto
    ATrans --> AProto
  end
  Trans <-->|"Tailscale WireGuard"| ATrans
```

**Host (macOS)**

- Binds TCP **17490** on the Tailscale interface only (`100.64.0.0/10`), never `0.0.0.0` in production.
- Serves `GET /v1/health`, `POST|DELETE /v1/pair`, `GET /v1/capabilities`, `GET /v1/ws`.
- Watches `NSPasteboard.general` and writes inbound text.

**Client (Android)**

- Does not listen. Dials the host over MagicDNS (`*.ts.net`) for cleartext `ws://`. CGNAT and Tailscale IPv6 ULA remain protocol-valid hosts; Android `network_security_config` cannot grant CIDR-scoped cleartext, so raw IP literals are not used for Android `ws://`. `wss://` via `tailscale cert` also works on `*.ts.net`.
- Runs a **foreground `specialUse` service** that keeps the WebSocket alive and **writes** inbound Mac clipboard text. Android 15 caps `dataSync` foreground services; a persistent Tailscale socket uses `FOREGROUND_SERVICE_TYPE_SPECIAL_USE`. On Android 10+, a foreground service **cannot read** `ClipboardManager.getPrimaryClip()` unless the app is focused or is the default IME.
- `RECEIVE_BOOT_COMPLETED` is not declared yet. It will be added when a `BootReceiver` is implemented to restart sync after reboot.
- Android → Mac therefore uses explicit, focused push paths (see [Android clipboard](#android-10-clipboard)).

Shared language is JSON envelopes defined in `protocol/schemas/`. Swift `MacroidProtocol` and Kotlin `dev.macroid.protocol` MUST stay field-compatible with those schemas.

## Pairing sequence

The human who can see the Mac proves they also hold the phone. Tailscale already proves both nodes are on the tailnet.

```mermaid
sequenceDiagram
  autonumber
  actor User
  participant Mac as macOS host
  participant TS as Tailscale
  participant Phone as Android client

  User->>Mac: Start pairing
  Mac->>Mac: Random 6-digit code, TTL 300s
  Mac->>User: Show code + QR (host, port, code, deviceId)
  User->>Phone: Scan QR or type MagicDNS + code
    Phone->>TS: Dial my-mac.tailnet.ts.net:17490 (MagicDNS; Android cleartext)
  Phone->>Mac: POST /v1/pair (pairingCode, deviceId, platform)
  alt code valid and source is CGNAT
    Mac->>Phone: 200 deviceToken, wsUrl, peerDeviceId
    Phone->>Phone: Store token in platform keystore
  else invalid / rate limited / not on tailnet
    Mac->>Phone: 401 / 429 / 403
  end
  Phone->>Mac: GET /v1/ws Authorization Bearer token (no query-string token)
  Phone->>Mac: device.hello
  Mac->>Phone: device.hello
  Note over Mac,Phone: Intersection of capabilities enables clipboard.text
```

QR payload (generic example):

```json
{
  "version": 1,
  "host": "my-mac.tailnet.ts.net",
  "port": 17490,
  "pairingCode": "482917",
  "deviceId": "11111111-1111-4111-8111-111111111111",
  "expiresAt": "2026-12-19T13:05:00.000Z"
}
```

Deep link form: `macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=482917&deviceId=…`.

## Clipboard sync and loop prevention

Without a hash guard, writing the peer’s clipboard retriggers the local watcher and the payload ping-pongs until someone kills the app.

**Identity of a snapshot** is `sha256(utf8(text))` plus `byteLength = len(utf8(text))`. Envelope `id` is *not* used for loop detection (each hop mints a new id).

```mermaid
sequenceDiagram
  autonumber
  actor User
  participant A as Phone ClipboardManager
  participant PA as Android LoopGuard
  participant WS as WebSocket
  participant PM as macOS LoopGuard
  participant B as Mac NSPasteboard

  User->>A: copy "hello"
  A->>PA: snapshot sha256=2cf24dba… byteLength=5
  PA->>PA: lastRemoteAppliedHash is unset — emit
  PA->>WS: clipboard.update
  WS->>PM: clipboard.update
  PM->>PM: LWW accepts; hash ≠ current Mac clipboard
  PM->>B: write "hello"
  PM->>PM: lastRemoteAppliedHash = 2cf24dba…
  B->>PM: watcher fires on our write
  PM->>PM: hash equals lastRemoteAppliedHash — drop echo
  PM->>WS: clipboard.ack status=applied
  Note over A,B: A later distinct local copy clears suppression so re-copying hello is allowed
```

Golden hashes live in `tests/protocol/vectors/valid/clipboard.update.*.json`. Implementations in Swift (`ClipboardDigest` / `LoopGuard`) and Kotlin (`ClipboardDigest` / `LoopGuard`) share the same fixtures:

| Text | UTF-8 bytes | SHA-256 |
| --- | ---: | --- |
| `hello` | 5 | `2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824` |
| `` (empty) | 0 | `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855` |
| `café ☕` | 9 | `a7e46d54289812af2aa5b08c2fbab5d24bccfc6586df55b187272c8a2a31c85f` |

Inbound updates whose hash or byteLength does not match UTF-8(text) are **rejected** (`clipboard.ack` `reason=hash_mismatch`) and never written.

### Concurrent copies

If Mac and phone copy different strings at the same time, both send `clipboard.update`. Each side applies [PROTOCOL.md §6.5](../protocol/PROTOCOL.md): later envelope `timestamp` wins; equal timestamps use lexicographically greater `sourceDeviceId`. The loser acks `rejected` / `stale`. Both devices converge on one string.

### Reconnect

After hello, both peers send `clipboard.request`. Replies carry the **original** copy timestamp. LWW picks a winner. Matching hashes ack `duplicate`.

## Android 10+ clipboard

```mermaid
flowchart TB
  subgraph inbound [Mac to Android]
    WS1[WebSocket clipboard.update]
    Svc[Foreground specialUse service]
    Write[setPrimaryClip]
    WS1 --> Svc --> Write
  end
  subgraph outbound [Android to Mac — default, no special permission]
    Tile[Quick Settings tile]
    Notif[Notification Push clipboard]
    Share[Share sheet]
    Focus[App focus / onResume]
    Act[Transparent ClipboardPushActivity]
    Tile --> Act
    Notif --> Act
    Focus --> Read[getPrimaryClip while focused]
    Act --> Read
    Share --> Push[clipboard.update]
    Read --> Push
  end
```

| Direction | Mechanism |
| --- | --- |
| Mac → Android | Automatic. Foreground service writes the clipboard. |
| Android → Mac (default) | One-tap QS tile (transparent focus activity), persistent notification action, Share sheet target, auto-push when Macroid is focused. |
| Android → Mac (optional) | Opt-in Shizuku UserService (shell UID 2000) listens to `IClipboard` and forwards primary-clip text through the same `clipboard.update` path. Disabled by default. See [Shizuku background sync](#optional-shizuku-background-sync). |

## Optional Shizuku background sync

Android 10+ blocks background `ClipboardManager` reads. Users who already run [Shizuku](https://shizuku.rikka.app/) can opt in to automatic phone → Mac sync:

1. Install Shizuku and start it (Wireless Debugging on Android 11+, or root / Sui).
2. In Macroid Settings, enable **Automatic Background Sync (Shizuku)** (off by default).
3. Grant Macroid the Shizuku permission when prompted.

Macroid then binds a Shizuku UserService that runs as shell UID 2000, which holds `READ_CLIPBOARD_IN_BACKGROUND`. The UserService registers a hidden `IOnPrimaryClipChangedListener` and returns clip text plus `ClipDescription.EXTRA_IS_SENSITIVE` over AIDL. Hidden `IClipboard` signatures differ across Android 10–16 and some One UI builds (`callingPackage`, `userId`, `attributionTag`, `deviceId`); Macroid tries those overloads defensively.

The captured clip still goes through the existing loop guard, sensitive-clip filter, UTF-8 `clipboard.update` payload, and 1 MiB size cap. Clips Macroid just wrote from the Mac are not re-broadcast. If Shizuku is missing, stopped, or the permission is revoked, Macroid tears the UserService down and the tile / notification / share / focus paths keep working. After a reboot, start Shizuku again unless the device uses root or Sui.

## Message router

Transport delivers envelopes to a namespace-keyed `MessageRouter` (`clipboard`, `device`, `file`, `notification`, `action`, `screen`, `terminal`, `ping`, `pong`). Feature agents register a `MessageHandling` implementation. Unknown namespaces are ignored. Do not add a second socket or a process-wide `onEnvelope` closure.

## Capability negotiation

First WebSocket message from each side is `device.hello`. A feature is enabled only if **both** advertise it. v1 clipboard apps require `clipboard.text`. v1.1 adds `clipboard.image` and `clipboard.html`; peers that omit those tokens keep text-only sync. File drop requires `file.drop` on both hellos and uses `file.drop.offer` / `accept` / `chunk` / `complete` / `cancel` on the same WebSocket. Notification mirroring requires `notification.mirror`. Quick actions require `action.invoke` on both hellos, and the Mac still default-denies each catalog action until the user grants it. Screen view requires `screen.view` on both hellos and uses `screen.start` / `stop` / `status` / `frame` on the same authenticated WebSocket. Screen control requires `screen.control` on both hellos and uses `screen.control` / `screen.control.status` / `screen.pointer` / `screen.key` on that same WebSocket; the Mac still default-denies pointer and keyboard injection until the user enables **Allow screen control**. The phone terminal requires `terminal.shell` on both hellos and uses `terminal.run` / `stop` / `output` / `status` on the same authenticated WebSocket; the Mac still default-denies shell commands until the user enables **Allow phone terminal**. Unknown future types are ignored by peers that do not implement them.

## Screen view

The paired phone can open a Mac screen stream from the connected home screen. Screen view is off on the Mac until the user turns on **Allow screen view**. After that opt-in, the Mac captures the main display only after `screen.start`, JPEG-encodes downscaled frames, and sends `screen.frame` on the existing Bearer-authenticated WebSocket. Capture requires macOS Screen Recording permission. If that permission is missing, the host requests it and both apps show a clear `permission_required` state. The Mac menu bar shows an eye indicator and a **Stop viewing** button while a phone is watching. The phone viewer supports pinch-zoom, pan, and landscape, and hides the status card while frames are live. If the Tailscale socket reconnects while that screen route is still open and the stream was live or still starting, the phone shows a short reconnecting state and sends `screen.start` again. A Mac **Stop viewing** or opt-out stays in effect until the phone reopens the view. Backgrounding or leaving the route still sends `screen.stop` and does not resume capture. Pointer and keyboard control is a separate opt-in described below.

## Screen control

The paired phone can click and type on the Mac while the screen stream is open. Opening the viewer stays look-only until the phone user turns on Control. Screen control is off on the Mac until the user confirms **Allow screen control**. After that opt-in, and only while **Allow screen view** is on and the stream is running, the phone sends normalized `screen.pointer` and `screen.key` events on the existing Bearer-authenticated WebSocket. The phone maps taps through the current zoom and pan, and can send two-finger scroll, double-tap, long-press right click, and Command, Option, Control, and Shift. Printable keys sent with Command or Control use the ANSI virtual key code; plain typing stays on the Unicode path. Injection requires macOS Accessibility permission. If that permission is missing, the host requests it and both apps show a clear `permission_required` state; the phone retries after Accessibility is granted. If the opt-in is off, both apps show `unavailable` / `disabled_on_host`. Pause on the phone and **Stop control** on the Mac stop injection and leave the stream view-only. Control also stops on `screen.stop`, disconnect, unpair, or when the Mac user turns the opt-in off.

## Phone terminal

The paired phone can open a Mac terminal from the connected home screen. After the user enables **Allow phone terminal** on the Mac, `terminal.run` starts one login-shell command, `terminal.output` streams stdout/stderr, and `terminal.stop` ends a running command. The host keeps a session working directory, starts it at the home folder, updates it after each command, and reports it on `terminal.status`. The phone shows that directory. Disconnect, unpair, or turning the terminal off resets the directory to home. The host ignores terminal messages until the WebSocket session is paired and Bearer-authenticated. If the Mac setting is off, both apps show `permission_required`. Disconnect or unpair stops any running command. Leaving the terminal screen leaves a running command alive; the home screen shows that running state and keeps Stop available. The phone keeps command history in memory for the app session, with recall, copy, and clear, and does not persist or log that history. The shell runs in its own process group so stop reaches child processes, and the Mac menu bar shows the command text with a Stop control. This runner cannot answer prompts. Commands inherit Macroid's privacy permissions; see [SECURITY.md](SECURITY.md).

## Notification mirroring (Android → Mac)

Android notification mirroring is opt-in and off by default. After the user enables **Notification mirroring** and grants Notification Access, `MacroidNotificationListenerService` forwards posted notifications as `notification.post` and removals as `notification.dismiss`. Ongoing / foreground-service posts, lock-screen-secret, local-only, group-summary, and Macroid’s own notifications are skipped. Bodies are replaced with `Notification content hidden` unless **Full notification text** is on.

The Mac shows inbound posts as `UNUserNotificationCenter` banners behind `MirroredNotificationPresenting` so unit tests do not need notification entitlements. Dismissing a banner sends `notification.dismiss` back to the originating phone; activating an action sends `notification.action`. Echo dismissals are suppressed on both sides.

## Heartbeats and reconnect

Either side may `ping` with a UUID `nonce`. The other must `pong` the same nonce. Recommended interval 15s; 45s of silence closes the socket (`4408`) and the Android client reconnects with exponential backoff (cap 30s). After reconnect, the client SHOULD send `clipboard.request` so it catches up without waiting for the next copy. If the phone screen viewer is still open and the host had not already stopped the stream, the client SHOULD also send `screen.start` again.

## Failure domains

| Failure | Behavior |
| --- | --- |
| Tailscale down | Connect fails; UI shows “tailnet unreachable” |
| Host not bound to CGNAT | Client cannot dial; host refuses non-CGNAT sources with 403 |
| Pairing expired | 401 `invalid_pairing_code`; generate a new code |
| Clipboard > 1 MiB | Do not send; inbound → ack `too_large` |
| Password manager origin | Watcher suppresses outbound update |

## Extending the system

New features add:

1. A `namespace.action` type and payload schema
2. A capability token
3. Golden vectors
4. A `MessageHandling` registration on the shared router — **do not** open a second socket

Keep `version: 1` for additive types. See [ROADMAP.md](ROADMAP.md).
