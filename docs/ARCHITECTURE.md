# Architecture

Macroid pairs one Mac with one Android phone on the same Tailscale network. The Mac hosts, the phone connects, and every feature shares a single WebSocket. This document explains how the pieces fit together.

**Contents**

- [Process layout](#process-layout)
- [Pairing](#pairing)
- [Clipboard sync](#clipboard-sync-and-loop-prevention) · [Android limits](#android-10-clipboard) · [Shizuku](#optional-shizuku-background-sync)
- [Messages and capabilities](#messages-and-capabilities)
- [Screen view](#screen-view) · [Screen control](#screen-control) · [Terminal](#phone-terminal)
- [Files](#files) · [Notifications](#notifications)
- [Reconnecting](#heartbeats-and-reconnect) · [Failures](#failure-domains) · [Extending](#extending-the-system)

See also the [protocol](../protocol/PROTOCOL.md), the [security model](SECURITY.md) and the [Tailscale guide](TAILSCALE_SETUP.md).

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
- Does not start on boot. Open the app once after a restart to resume syncing.
- Android → Mac therefore uses explicit, focused push paths (see [Android clipboard](#android-10-clipboard)).

Shared language is JSON envelopes defined in `protocol/schemas/`. Swift `MacroidProtocol` and Kotlin `dev.macroid.protocol` MUST stay field-compatible with those schemas.

## Pairing

Tailscale proves both devices are on your network. The code proves that the person holding the phone can also see the Mac.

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

Writing the other device’s clipboard triggers the local watcher. Without a guard, the same text would bounce between the devices forever. Macroid recognizes its own writes by their hash.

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
2. In Macroid Settings, enable **Automatic sync with Shizuku** (off by default).
3. Grant Macroid the Shizuku permission when prompted.

Macroid then binds a Shizuku UserService that runs as shell UID 2000, which holds `READ_CLIPBOARD_IN_BACKGROUND`. The UserService registers a hidden `IOnPrimaryClipChangedListener` and returns clip text plus `ClipDescription.EXTRA_IS_SENSITIVE` over AIDL. Hidden `IClipboard` signatures differ across Android 10–16 and some One UI builds (`callingPackage`, `userId`, `attributionTag`, `deviceId`); Macroid tries those overloads defensively.

The captured clip still goes through the existing loop guard, sensitive-clip filter, UTF-8 `clipboard.update` payload, and 1 MiB size cap. Clips Macroid just wrote from the Mac are not re-broadcast. If Shizuku is missing, stopped, or the permission is revoked, Macroid tears the UserService down and the tile / notification / share / focus paths keep working. After a reboot, start Shizuku again unless the device uses root or Sui.

## Messages and capabilities

Every message is an envelope with a `namespace.action` type. The transport hands it to a `MessageRouter`, which picks the handler registered for that namespace. Unknown namespaces are ignored.

The first message from each side is `device.hello`, which lists its capabilities. A feature is available only when **both** sides list it, so an older app keeps working with what it knows.

| Feature | Capability | Messages | Also needs consent |
| --- | --- | --- | --- |
| Clipboard text | `clipboard.text` | `clipboard.update`, `ack`, `request` | |
| Images, HTML, RTF | `clipboard.image`, `clipboard.html` | `clipboard.image`, `clipboard.update` | |
| File transfer | `file.drop` | `file.drop.offer`, `accept`, `chunk`, `complete`, `cancel` | Receiver accepts each file |
| Browse phone files | `file.browse` | `file.list`, `file.list.result`, `file.pull` | Android storage permission |
| Rename, delete | `file.manage` | `file.rename`, `file.delete`, `file.mutate.result` | Mac confirms each delete |
| Notifications | `notification.mirror` | `notification.post`, `dismiss`, `action` | Phone: Mirror to Mac |
| Quick actions | `action.invoke` | `action.invoke` and its result | Mac: each action |
| Screen view | `screen.view` | `screen.start`, `stop`, `status`, `frame` | Mac: Allow screen view |
| Screen control | `screen.control` | `screen.control`, `screen.pointer`, `screen.key` | Mac: Allow screen control |
| Terminal | `terminal.shell` | `terminal.run`, `stop`, `output`, `status` | Mac: Allow phone terminal |

## Screen view

After the user turns on **Allow screen view**, the phone can ask for the Mac's main display.

1. The phone sends `screen.start`. Nothing is captured before that.
2. The Mac captures the display, scales it down and sends JPEG `screen.frame` messages.
3. The phone draws each frame, with local zoom and pan in any orientation.

| Situation | What happens |
| --- | --- |
| Screen Recording permission is missing | The Mac asks for it, and both apps show `permission_required` |
| The connection drops while watching | The phone shows a reconnecting state and sends `screen.start` again |
| **Stop viewing** is pressed on the Mac | The stream ends and stays off until the phone reopens the view |
| The phone leaves the view or goes to the background | It sends `screen.stop` |

The Mac menu bar shows an eye while a phone is watching.

## Screen control

Watching is always view-only until the phone user taps **Control the Mac**. The Mac must also have **Allow screen control** on, the Accessibility permission granted and a stream running.

**Pointer.** The phone acts as a trackpad. It keeps its own pointer position, moves it by the finger's travel with mild acceleration, and draws a ring there straight away. The Mac's real cursor follows a few frames later. Positions are sent as fractions of the display, so resolution does not matter.

| Gesture | `screen.pointer` |
| --- | --- |
| Slide | `move`, at most one about every 30 ms |
| Tap | `click`. Quick taps raise `clickCount` to 2 and 3 |
| Hold, or two-finger tap | `click` with the right button |
| Hold, then slide | `down`, `move`, `up` |
| Slide two fingers | `scroll`, in whole lines with the remainder carried over |
| Pinch | Nothing. Zoom is local to the phone |

On a tall phone the view starts zoomed in and pans to keep the pointer visible.

**Keyboard.** A hidden text field receives whatever the phone's keyboard produces, including swipes and autocorrect. Macroid compares each edit with the last and sends the difference as `screen.key` messages. Modifiers from the key row apply to one press. With ⌘ or ⌃ held, letters are sent as key codes so shortcuts work in any keyboard layout. Plain typing is sent as Unicode text.

Control ends when either side presses **Stop**, and on disconnect, unpair, the end of the stream, or when the setting is turned off. The Mac releases any button still held.

## Phone terminal

After the user turns on **Allow phone terminal**, the phone can run one command at a time in the Mac's login shell.

- `terminal.run` starts a command, `terminal.output` streams its output and `terminal.stop` ends it along with any child processes.
- The working directory starts at the home folder and follows `cd`. It resets on disconnect, unpair or when the setting is turned off.
- Leaving the terminal screen does not stop a command. The home screen shows that it is running and offers **Stop**.
- Command history stays in memory for the app session.
- Commands cannot answer interactive prompts.

Commands run with Macroid's own macOS permissions. See the [security model](SECURITY.md#phone-terminal).

## Files

**Transfers.** Either side can offer a file. The receiver sees the name, size and sender, and accepts or declines. Chunks travel over the shared WebSocket, can resume after a short disconnect, and are checked against a SHA-256 hash of the whole file. Files are saved to Downloads on both platforms.

**Phone files.** The Mac can browse `Downloads`, `Documents`, `Pictures` and `Movies` on the phone. Paths are relative to those folders, and anything that tries to leave them is refused. Downloading a file asks the phone to start a normal transfer, which the Mac accepts without a second prompt because the user just requested it. Renaming and deleting are separate messages, and the Mac asks before every delete.

## Notifications

Mirroring goes from Android to the Mac and is off by default. Once **Mirror to Mac** is on and Notification Access is granted, the phone forwards new notifications and their removal.

- Skipped: ongoing and foreground-service notifications, lock-screen secrets, local-only posts, group summaries and Macroid's own.
- Message text is replaced with `Notification content hidden` unless **Show full text** is on.
- Dismissing or acting on a banner on the Mac does the same on the phone.

## Heartbeats and reconnect

Either side may `ping` with a UUID `nonce`. The other must `pong` the same nonce. Recommended interval 15s; 45s of silence closes the socket (`4408`) and the Android client reconnects with exponential backoff (cap 30s). After reconnect, the client SHOULD send `clipboard.request` so it catches up without waiting for the next copy. If the phone screen viewer is still open and the host had not already stopped the stream, the client SHOULD also send `screen.start` again.

## Failure domains

| Failure | Behavior |
| --- | --- |
| Tailscale down | Connect fails; the phone shows “Mac unreachable” with Retry |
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
