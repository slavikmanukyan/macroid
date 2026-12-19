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

- Does not listen. Dials the host over MagicDNS or CGNAT.
- Runs a **foreground `dataSync` service** so clipboard callbacks survive backgrounding (Android 10+ restrictions).
- Optional Quick Settings tile toggles the service.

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
  Phone->>TS: Dial my-mac.tailnet.ts.net:17490
  Phone->>Mac: POST /v1/pair (pairingCode, deviceId, platform)
  alt code valid and source is CGNAT
    Mac->>Phone: 200 deviceToken, wsUrl, peerDeviceId
    Phone->>Phone: Store token in platform keystore
  else invalid / rate limited / not on tailnet
    Mac->>Phone: 401 / 429 / 403
  end
  Phone->>Mac: GET /v1/ws Authorization Bearer token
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
  PA->>PA: not in lastAppliedHashes
  PA->>WS: clipboard.update
  WS->>PM: clipboard.update
  PM->>PM: hash ≠ current Mac clipboard
  PM->>B: write "hello"
  PM->>PM: remember 2cf24dba…
  B->>PM: watcher fires on our write
  PM->>PM: hash in lastAppliedHashes — drop
  PM->>WS: clipboard.ack status=applied
  Note over A,B: If Mac later echoes the same bytes, phone LoopGuard drops too
```

Golden hashes live in `tests/protocol/vectors/valid/clipboard.update.*.json`. Implementations in Swift (`ClipboardDigest` / `LoopGuard`) and Kotlin (`ClipboardDigest` / `LoopGuard`) share the same fixtures:

| Text | UTF-8 bytes | SHA-256 |
| --- | ---: | --- |
| `hello` | 5 | `2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824` |
| `` (empty) | 0 | `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855` |
| `café ☕` | 9 | `a7e46d54289812af2aa5b08c2fbab5d24bccfc6586df55b187272c8a2a31c85f` |

Inbound updates whose hash or byteLength does not match UTF-8(text) are **rejected** (`clipboard.ack` `reason=hash_mismatch`) and never written.

## Capability negotiation

First WebSocket message from each side is `device.hello`. A feature is enabled only if **both** advertise it. v1 clipboard apps require `clipboard.text`. Unknown future types (`file.drop.offer`, `notification.post`) are ignored by v1 peers.

## Heartbeats and reconnect

Either side may `ping` with a UUID `nonce`. The other must `pong` the same nonce. Recommended interval 15s; 45s of silence closes the socket (`4408`) and the Android client reconnects with exponential backoff (cap 30s). After reconnect, the client SHOULD send `clipboard.request` so it catches up without waiting for the next copy.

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
4. A platform implementation behind the existing transport — **do not** open a second socket

Keep `version: 1` for additive types. See [ROADMAP.md](ROADMAP.md).
