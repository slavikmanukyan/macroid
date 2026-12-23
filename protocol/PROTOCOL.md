# Macroid Protocol v1

This document is the **source of truth** for the Macroid wire protocol. Implementations in `macos/` and `android/` MUST match these contracts. JSON Schemas in [`schemas/`](schemas/) and golden vectors in [`tests/protocol/`](../tests/protocol/) are normative for field types, required keys, and validation.

Machine-readable constants live in [`constants.json`](constants.json).

---

## 1. Goals

Macroid connects a **macOS** computer and an **Android** phone over a **Tailscale tailnet**. v1 delivers bidirectional UTF-8 clipboard sync. The envelope, capability negotiation, pairing, and transport are designed so later features (file drop, images, notifications, quick actions) can be added as new `type` values without breaking v1 peers.

Non-goals for v1:

- Relaying traffic through any Macroid-operated cloud
- Multi-device mesh beyond a paired phone ↔ Mac pair (the protocol does not forbid extra peers; the reference apps pair 1:1)
- End-to-end encryption *beyond* Tailscale WireGuard plus the pairing token (see [docs/SECURITY.md](../docs/SECURITY.md))

---

## 2. Roles and topology

| Role | Typical device | Listens | Dials |
| --- | --- | --- | --- |
| **Host** | macOS menu bar app | HTTP + WebSocket on the Tailscale interface | Optional: not required in v1 |
| **Client** | Android app | Does not expose a server in v1 | HTTP pairing + WebSocket `/v1/ws` |

Traffic stays on the tailnet. Example (generic, not real) addresses:

- MagicDNS: `my-mac.tailnet.ts.net`
- Tailscale CGNAT: `100.64.0.10`

Default listen port: **17490** (`protocol/constants.json` → `defaultPort`).

```
Android  ── Tailscale WireGuard ──  macOS
(client)     100.64.0.0/10          (host)
             MagicDNS
```

---

## 3. Transport

All v1 URLs are rooted at `http://<tailscale-host>:17490`. Implementations MAY use `https://` later; v1 assumes **Tailscale provides the encrypted pipe**, so cleartext HTTP *inside the tailnet* is acceptable. Do **not** expose these ports on LAN or public interfaces.

IPv6 host literals MUST be bracketed in URLs (`http://[fd7a:115c:a1e0::1]:17490`, `ws://[fd7a:115c:a1e0::1]:17490/v1/ws`, `wss://…`).

**Android cleartext policy (normative for the Android client):** Android `network_security_config` can allow cleartext only by domain name, not by CIDR. Cleartext `http://` / `ws://` on Android therefore REQUIRES MagicDNS (`*.ts.net`, enabled by default in Tailscale). `wss://` issued with `tailscale cert` also works on `*.ts.net`. CGNAT (`100.64.0.0/10`) and Tailscale IPv6 ULA literals remain valid protocol hosts (schemas, vectors, macOS), but the Android client MUST NOT open cleartext sockets to raw IP literals. See [docs/TAILSCALE_SETUP.md](../docs/TAILSCALE_SETUP.md) and [docs/SECURITY.md](../docs/SECURITY.md).

### 3.1 Bind policy

The host MUST bind the server to:

1. The node’s Tailscale IPv4 address in `100.64.0.0/10`, and/or
2. Loopback (`127.0.0.1`) for local development only

The host MUST NOT bind `0.0.0.0` or a non-Tailscale LAN/public address in non-development builds. Incoming TCP connections whose source is not in `100.64.0.0/10` (or loopback in development) MUST be rejected with **403**.

### 3.2 HTTP endpoints

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/v1/health` | none | Liveness. Safe to scrape. |
| `POST` | `/v1/pair` | pairing code | Exchange a short-lived pairing code for a device token. |
| `DELETE` | `/v1/pair` | Bearer token | Revoke the calling device’s pairing. |
| `GET` | `/v1/capabilities` | Bearer token | Current host capability document (same shape as `device.hello` payload). |
| `GET` | `/v1/ws` | Bearer token | WebSocket upgrade for the message bus. |

Unknown `/v1/*` paths return **404**. A future `/v2` MAY coexist.

#### `GET /v1/health`

**200** response (`application/json`):

```json
{
  "status": "ok",
  "protocolVersion": 1,
  "appVersion": "0.1.0",
  "deviceId": "11111111-1111-4111-8111-111111111111",
  "uptimeSeconds": 42
}
```

`deviceId` MAY be omitted until the host has a stable identity. `status` is `ok` or `degraded`.

#### `POST /v1/pair`

Request body: [pairing request](#72-pairing-request) schema.

Success **200**: [pairing response](#73-pairing-response).

Errors:

| Status | Code | When |
| --- | --- | --- |
| 400 | `invalid_pairing_payload` | JSON/schema failure |
| 401 | `invalid_pairing_code` | Wrong or expired code |
| 403 | `not_on_tailnet` | Source IP outside CGNAT (and not loopback in dev) |
| 409 | `already_paired` | This `deviceId` is paired; caller should unpair first |
| 429 | `pairing_rate_limited` | Too many failed attempts |

Pairing failure policy (normative):

1. The **5**-attempt limit (`pairingMaxAttempts`) is **global** on the host, not per code and not per source IP. After 5 failed `POST /v1/pair` attempts in a **300s** window (`pairingTtlSeconds`), further attempts MUST return **429** `pairing_rate_limited` until the window elapses.
2. **Any** failed pairing attempt (wrong code, expired code, or schema-valid body with a bad code) MUST **invalidate** the current pairing code immediately. The host MUST generate a new code (and QR) before another pair can succeed. Successful pairing also consumes the code.
3. Schema failures (**400**) count toward the global limit and also invalidate the current code.

#### `GET /v1/capabilities`

Returns the host’s `device.hello` **payload** (not wrapped in an envelope). **401** if the Bearer token is missing or unknown.

#### `DELETE /v1/pair`

Revokes the token presented in `Authorization`. **204** on success. **401** if unauthorized.

### 3.3 WebSocket `/v1/ws`

1. Client MUST send `Authorization: Bearer <deviceToken>` on the WebSocket upgrade request. Hosts MUST NOT accept a query-string token (`?access_token=` or any other query parameter). Tokens in URLs leak into HTTP access logs, crash breadcrumbs, and proxy traces.
2. After upgrade, **both** peers MUST send `device.hello` as their first envelope within **10 seconds**.
3. If capability negotiation fails (see [§5](#5-capability-negotiation)), the socket is closed with code `4403`.
4. Subsequent messages are JSON text frames, one envelope per frame.
5. Binary frames are **reserved**. v1 peers MUST close with `4400` if they receive a binary frame. File drop (v1.2) stays on JSON **text** frames; chunk bytes travel as Base64 inside `file.drop.chunk` (see [§12](#12-file-drop)).
6. Maximum frame size: **2,621,440** bytes (2.5 MiB). A 1 MiB UTF-8 clipboard payload can expand under JSON escaping (`\"`, `\\`, `\u00XX`) plus envelope overhead; the frame cap MUST stay above that expanded size so the host returns a `too_large` ack instead of closing `4420`. Larger frames → close `4420`.

Close codes (v1):

| Code | Meaning |
| --- | --- |
| 1000 | Normal |
| 4400 | Protocol / schema error |
| 4401 | Unauthorized (late auth failure) |
| 4403 | Capability negotiation failed |
| 4408 | Heartbeat timeout |
| 4420 | Frame too large |

---

## 4. Message envelope

Every WebSocket text frame is a JSON object:

```json
{
  "version": 1,
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "type": "clipboard.update",
  "timestamp": "2026-12-19T13:00:00.000Z",
  "sourceDeviceId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "payload": {}
}
```

| Field | Type | Rules |
| --- | --- | --- |
| `version` | integer | MUST be `1` for this document. Unknown versions → close `4400`. |
| `id` | UUID string | Unique per message. Receivers use it for `clipboard.ack` correlation and duplicate detection. Lowercase 8-4-4-4-12. |
| `type` | string | `ping`, `pong`, or `namespace.action` (see below). |
| `timestamp` | string | RFC 3339 / ISO-8601. Senders MUST emit UTC with a `Z` suffix; fractional seconds are allowed and used in golden vectors (e.g. `.000Z`). Receivers MUST accept fractional and non-fractional seconds, and MUST accept `+00:00` as equivalent to `Z`. |
| `sourceDeviceId` | UUID string | Stable identity of the sender. |
| `payload` | object | Type-specific. MUST be present (empty object `{}` is valid). |

`type` grammar:

```
type       = "ping" / "pong" / namespaced
namespaced = namespace "." action *("." action)
namespace  = 1*(ALPHA / DIGIT)
action     = 1*(ALPHA / DIGIT)
ALPHA      = %x61-7A   ; lowercase a-z only
DIGIT      = %x30-39
```

v1 registered types:

| Type | Direction | Payload schema |
| --- | --- | --- |
| `device.hello` | both, first message | [`device.hello.json`](schemas/device.hello.json) |
| `clipboard.update` | both | [`clipboard.update.json`](schemas/clipboard.update.json) |
| `clipboard.ack` | both | [`clipboard.ack.json`](schemas/clipboard.ack.json) |
| `clipboard.request` | both | [`clipboard.request.json`](schemas/clipboard.request.json) |
| `clipboard.image` | both | [`clipboard.image.json`](schemas/clipboard.image.json) |
| `clipboard.image.cancel` | both | [`clipboard.image.cancel.json`](schemas/clipboard.image.cancel.json) |
| `notification.post` | Android → Mac | [`notification.post.json`](schemas/notification.post.json) |
| `notification.dismiss` | both | [`notification.dismiss.json`](schemas/notification.dismiss.json) |
| `notification.action` | Mac → Android | [`notification.action.json`](schemas/notification.action.json) |
| `action.invoke` | Android → macOS | [`action.invoke.json`](schemas/action.invoke.json) |
| `action.result` | macOS → Android | [`action.result.json`](schemas/action.result.json) |
| `ping` | both | [`ping.json`](schemas/ping.json) |
| `pong` | both | [`pong.json`](schemas/pong.json) |
| `file.drop.offer` | both | [`file.drop.offer.json`](schemas/file.drop.offer.json) |
| `file.drop.accept` | both | [`file.drop.accept.json`](schemas/file.drop.accept.json) |
| `file.drop.chunk` | both | [`file.drop.chunk.json`](schemas/file.drop.chunk.json) |
| `file.drop.complete` | both | [`file.drop.complete.json`](schemas/file.drop.complete.json) |
| `file.drop.cancel` | both | [`file.drop.cancel.json`](schemas/file.drop.cancel.json) |
| `screen.start` | Android → macOS | [`screen.start.json`](schemas/screen.start.json) |
| `screen.stop` | Android → macOS | [`screen.stop.json`](schemas/screen.stop.json) |
| `screen.status` | macOS → Android | [`screen.status.json`](schemas/screen.status.json) |
| `screen.frame` | macOS → Android | [`screen.frame.json`](schemas/screen.frame.json) |
| `terminal.run` | Android → macOS | [`terminal.run.json`](schemas/terminal.run.json) |
| `terminal.stop` | Android → macOS | [`terminal.stop.json`](schemas/terminal.stop.json) |
| `terminal.output` | macOS → Android | [`terminal.output.json`](schemas/terminal.output.json) |
| `terminal.status` | macOS → Android | [`terminal.status.json`](schemas/terminal.status.json) |
| `screen.control` | Android → macOS | [`screen.control.json`](schemas/screen.control.json) |
| `screen.control.status` | macOS → Android | [`screen.control.status.json`](schemas/screen.control.status.json) |
| `screen.pointer` | Android → macOS | [`screen.pointer.json`](schemas/screen.pointer.json) |
| `screen.key` | Android → macOS | [`screen.key.json`](schemas/screen.key.json) |
| `file.drop.ack` | both | [`file.drop.ack.json`](schemas/file.drop.ack.json) |
| `file.list` | Mac → Android | [`file.list.json`](schemas/file.list.json) |
| `file.list.result` | Android → Mac | [`file.list.result.json`](schemas/file.list.result.json) |
| `file.pull` | Mac → Android | [`file.pull.json`](schemas/file.pull.json) |
| `file.rename` | Mac → Android | [`file.rename.json`](schemas/file.rename.json) |
| `file.delete` | Mac → Android | [`file.delete.json`](schemas/file.delete.json) |
| `file.mutate.result` | Android → Mac | [`file.mutate.result.json`](schemas/file.mutate.result.json) |

Unknown `type` values: the receiver MUST ignore the envelope (do not close). Dispatch is by **namespace** (`clipboard`, `device`, `file`, …) so feature modules can register independently. This is how v1 peers stay compatible when a v1.1 peer sends `clipboard.image` or `file.drop.offer`.

**Envelope vs payload extensibility (normative):**

- Unknown **top-level envelope** fields MUST be rejected (close `4400` / HTTP 400). Envelope `additionalProperties` is `false`.
- Unknown fields **inside `payload`** MUST be ignored by receivers. Payload schemas allow additional properties so a v1.1 sender can add optional keys without breaking v1. v1 senders MUST still emit only the fields defined for that type.
- CI golden vectors pin the v1 field set; extra payload keys are a runtime compatibility rule, not a license to skip schema updates when adding official fields.

---

## 5. Capability negotiation

### 5.1 `device.hello` payload

```json
{
  "deviceId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "deviceName": "My Mac",
  "platform": "macos",
  "appVersion": "0.1.0",
  "protocolVersion": 1,
  "capabilities": ["clipboard.text", "clipboard.request", "file.drop"],
  "limits": {
    "maxClipboardBytes": 1048576,
    "maxClipboardHtmlBytes": 1048576,
    "maxClipboardImageBytes": 8388608,
    "maxClipboardImageDimension": 4096,
    "maxFileDropBytes": 268435456
  }
}
```

| Field | Rules |
| --- | --- |
| `deviceId` | MUST equal envelope `sourceDeviceId`. |
| `deviceName` | 1–64 characters, user-visible, **no secrets**. |
| `platform` | `macos` or `android` in v1. |
| `appVersion` | SemVer string. |
| `protocolVersion` | `1`. |
| `capabilities` | Unique, sorted recommended. v1 values listed below. |
| `limits.maxClipboardBytes` | Receiver’s max accept size for `text/plain`. Default `1048576`. |
| `limits.maxClipboardHtmlBytes` | Optional. Max UTF-8 size of `html` / `rtf`. Default `1048576`. |
| `limits.maxClipboardImageBytes` | Optional. Max decoded image size. Default `8388608`. |
| `limits.maxClipboardImageDimension` | Optional. Max width or height in pixels. Default `4096`. |
| `limits.maxFileDropBytes` | Receiver’s max file-drop size. Default `268435456` (256 MiB). Optional on the wire; missing means the default. |

v1 capability tokens:

| Token | Meaning |
| --- | --- |
| `clipboard.text` | Send/receive `clipboard.update` with `text/plain`. |
| `clipboard.request` | Honor `clipboard.request`. |
| `clipboard.sensitive` | Understand optional `sensitive` on updates (v1 senders MAY omit). |
| `clipboard.image` | Send/receive `clipboard.image` / `clipboard.image.cancel` (v1.1). |
| `clipboard.html` | Send/receive optional `html` / `rtf` on `clipboard.update` (v1.1). |
| `file.drop` | Send/receive `file.drop.*` on the same WebSocket. |
| `file.browse` | List phone files with `file.list` / `file.list.result` and request a download with `file.pull`. |
| `file.manage` | Rename or delete a listed phone file with `file.rename` / `file.delete`. The phone replies with `file.mutate.result`. |
| `notification.mirror` | Send/receive `notification.post`, `notification.dismiss`, and `notification.action`. |
| `action.invoke` | Send/receive `action.invoke` / `action.result` for the allowlisted catalog. |
| `screen.view` | Send/receive `screen.start` / `screen.stop` / `screen.status` / `screen.frame` for a Mac screen stream. |
| `terminal.shell` | Send/receive `terminal.run` / `terminal.stop` / `terminal.output` / `terminal.status` so the paired phone can run a Mac shell command. |
| `screen.control` | Send/receive `screen.control` / `screen.control.status` / `screen.pointer` / `screen.key` so the paired phone can click and type on the viewed Mac screen. |

Intersection rules:

1. A feature is **enabled** only if **both** hellos advertise the capability.
2. Effective `maxClipboardBytes` is `min(self, peer, 1048576)`.
3. Effective image limits are the min of each peer’s advertised value and the protocol default. Missing optional limits use the protocol default.
4. Effective `maxFileDropBytes` is `min(self, peer, 268435456)` when both advertise `file.drop`.
5. If the intersection does not include `clipboard.text`, either peer MAY close `4403` (clipboard-only apps SHOULD).
6. `file.drop` is enabled only when **both** hellos advertise it. Missing `file.drop` MUST NOT close the socket.
7. `deviceId` in hello MUST match the paired device; mismatch → close `4401`.
8. Peers that omit `clipboard.image` or `clipboard.html` keep **text-only** sync. Senders MUST NOT emit `clipboard.image` or `html`/`rtf` fields to a peer that did not advertise the matching token. Receivers that lack the token MUST ignore those types/fields.
9. Notification mirroring is enabled only when **both** hellos include `notification.mirror`. Peers that omit the token MUST ignore `notification.*` types (unknown-type rule still applies).
10. Quick actions are enabled only when **both** hellos include `action.invoke`. The Mac still default-denies each catalog action until the user grants it.
11. Screen view is enabled only when **both** hellos include `screen.view`. Missing `screen.view` MUST NOT close the socket. Peers that omit the token MUST ignore `screen.*` types.
12. The phone terminal is enabled only when **both** hellos include `terminal.shell`. Missing `terminal.shell` MUST NOT close the socket. Peers that omit the token MUST ignore `terminal.*` types. The Mac MUST still default-deny shell commands until the user enables the phone terminal in Settings.
13. Screen control is enabled only when **both** hellos include `screen.control`. Missing `screen.control` MUST NOT close the socket. Peers that omit the token MUST ignore `screen.control`, `screen.control.status`, `screen.pointer`, and `screen.key`. The Mac MUST still default-deny pointer and keyboard injection until the user enables **Allow screen control**. View-only `screen.view` MUST keep working when `screen.control` is absent or denied.
14. File browse is enabled only when **both** hellos include `file.browse`. Missing `file.browse` MUST NOT close the socket.
15. File rename and delete are enabled only when **both** hellos include `file.manage`. Missing `file.manage` MUST NOT close the socket.

---

## 6. Clipboard sync

### 6.1 `clipboard.update`

```json
{
  "mimeType": "text/plain",
  "text": "hello",
  "sha256": "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
  "byteLength": 5,
  "originApp": "com.apple.Safari",
  "sensitive": false
}
```

| Field | Required | Rules |
| --- | --- | --- |
| `mimeType` | yes | v1: `text/plain` only. |
| `text` | yes | Unicode string. MUST be well-formed UTF-8 on the wire (JSON). |
| `sha256` | yes | Lowercase hex SHA-256 of the **UTF-8 bytes** of `text` (not the JSON string with escapes). |
| `byteLength` | yes | `len(utf8(text))`. MUST equal that length. `0` is allowed (empty clipboard). |
| `originApp` | no | Bundle ID / Android package of the source app when known. |
| `sensitive` | no | If `true`, the receiver SHOULD skip writing to the system clipboard unless the user opted in to sensitive sync. |
| `html` | no | Optional `text/html` representation. Requires `htmlSha256` and `htmlByteLength`. |
| `htmlSha256` | no | Lowercase hex SHA-256 of the UTF-8 bytes of `html`. |
| `htmlByteLength` | no | `len(utf8(html))`. Max `1048576`. |
| `rtf` | no | Optional `application/rtf` representation. Requires `rtfSha256` and `rtfByteLength`. |
| `rtfSha256` | no | Lowercase hex SHA-256 of the UTF-8 bytes of `rtf`. |
| `rtfByteLength` | no | `len(utf8(rtf))`. Max `1048576`. |

`mimeType` on `clipboard.update` remains `text/plain`. HTML/RTF are extra representations of the same clip. Loop prevention and LWW still use `sha256` of the UTF-8 `text`. Receivers that did not negotiate `clipboard.html` MUST ignore `html`/`rtf` and apply `text` only. Senders MUST keep `text` + `html` + `rtf` UTF-8 bytes small enough that the JSON envelope stays within `maxFrameBytes` (2.5 MiB); if the combined representations would overflow, drop `rtf` first, then `html`.

Reject (do not apply, send `clipboard.ack` with `rejected`) when:

- `byteLength` > negotiated max
- `sha256` does not match `sha256(utf8(text))`
- `byteLength` does not match `len(utf8(text))`
- `mimeType` is unsupported

### 6.2 Loop prevention (normative)

Clipboard watchers fire on **our own writes**. Without a guard, A→B→A loops until the socket melts.

A ring buffer of recently sent/applied hashes is **not** allowed: it drops a legitimate re-copy of an earlier string (`A` copies `hello`, later copies `hello` again) and it cannot resolve two devices copying at once.

**Algorithm (both platforms):**

1. Keep a single optional digest: `lastRemoteAppliedHash` — the SHA-256 of the snapshot **most recently written because of an inbound** `clipboard.update`. Do **not** record hashes of local copies or outbound sends.
2. **On inbound `clipboard.update`:** if `h` equals the current local clipboard hash, ack `duplicate` and do not write. Otherwise run [LWW](#65-last-writer-wins-conflict-resolution). If this update wins, write to the system clipboard and set `lastRemoteAppliedHash = h` **before** the OS watcher can observe the write.
3. **On local clipboard change:** compute `h`. If `h == lastRemoteAppliedHash`, this is the echo of our own remote-apply write — **do not send**. If `h` is any other value, this is a **distinct local change**: clear `lastRemoteAppliedHash` and send `clipboard.update`.
4. Re-copy of an earlier string after a distinct intervening copy MUST be sent. Example: local `hello` → remote applied `world` (suppression = `world`) → local `hello` again (distinct, emit).

`sha256` is the identity of clipboard *content*. Loop prevention uses only `lastRemoteAppliedHash`. Conflict resolution uses envelope `timestamp` and `sourceDeviceId` (see §6.5). Do not use envelope `id` for either — each hop mints a new `id`.

### 6.3 `clipboard.ack`

```json
{
  "messageId": "550e8400-e29b-41d4-a716-446655440000",
  "status": "applied",
  "reason": null
}
```

| `status` | Meaning |
| --- | --- |
| `applied` | Wrote to the local clipboard. |
| `duplicate` | Hash matched current/recent clipboard; no write. |
| `rejected` | Schema, size, hash, policy, or LWW failure. `reason` SHOULD be a stable snake_case token (`hash_mismatch`, `too_large`, `unsupported_mime`, `sensitive_blocked`, `stale`). |

Receivers of `clipboard.update` SHOULD ack within **5 seconds**. Missing acks are not retried in v1 (the next local change will send a new update).

### 6.4 `clipboard.request`

```json
{
  "mimeTypes": ["text/plain"]
}
```

The receiver SHOULD respond with a `clipboard.update` of the current clipboard if it is non-empty and allowed, otherwise send nothing if empty. `mimeTypes` omitted means “any negotiated type” (`text/plain`, and `text/html` / `application/rtf` / `image/png` / `image/jpeg` when the matching capability is enabled). If the current clip is an image and `clipboard.image` is negotiated, the receiver SHOULD reply with `clipboard.image` chunk(s) instead of (or in addition to) a text fallback.

**Reconnect resolution (normative):**

1. After `device.hello` succeeds, **both** peers SHOULD send `clipboard.request`.
2. Each peer that has a non-empty allowed clipboard replies with `clipboard.update` stamped with the **original** local-copy timestamp (not “now”), so LWW still reflects when the user copied.
3. Each receiver applies §6.5 against its current stamp. The later timestamp wins; equal timestamps use lexicographic `sourceDeviceId`.
4. If both replies carry the same `sha256`, both sides ack `duplicate` and stay converged.
5. Do not treat the reconnect exchange as a local copy (do not clear `lastRemoteAppliedHash` except via the normal inbound-apply path).

### 6.5 Last-writer-wins conflict resolution

Each peer tracks the stamp of the clipboard snapshot it currently believes is authoritative:

```
stamp = { timestamp, sourceDeviceId, sha256 }
```

- Local copies stamp `timestamp = now` (UTC) and `sourceDeviceId = local device id`.
- Inbound updates use the envelope `timestamp` and `sourceDeviceId`.

**Compare `incoming` vs `current`:**

1. If `incoming.sha256 == current.sha256` → duplicate; do not write.
2. Else if `incoming.timestamp > current.timestamp` → incoming wins.
3. Else if `incoming.timestamp < current.timestamp` → incoming loses; ack `rejected` with `reason: "stale"`.
4. Else timestamps are equal: the lexicographically **greater** `sourceDeviceId` wins. The loser acks `rejected` / `stale`.

Apply the winner, then set `current` to the winner’s stamp. Simultaneous copies on Mac and Android therefore converge on one string instead of remaining split.

Clock skew: stamps use the sender’s clock. Pairing and Tailscale do not sync clocks; LWW is best-effort. A badly skewed clock can delay a write until a later copy; it MUST NOT create a loop.

### 6.6 `clipboard.image` (v1.1)

Images travel as JSON text frames. Binary WebSocket frames remain reserved ([§10.1](#101-reserved-binary--chunk-framing)). Each `clipboard.image` envelope carries one Base64 chunk of a PNG or JPEG.

```json
{
  "transferId": "550e8400-e29b-41d4-a716-446655440099",
  "mimeType": "image/png",
  "width": 1,
  "height": 1,
  "sha256": "ebf4f635a17d10d6eb46ba680b70142419aa3220f228001a036d311a22ee9d2a",
  "byteLength": 67,
  "chunkIndex": 0,
  "chunkCount": 1,
  "chunkSha256": "ebf4f635a17d10d6eb46ba680b70142419aa3220f228001a036d311a22ee9d2a",
  "chunkByteLength": 67,
  "data": "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACklEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg==",
  "sensitive": false
}
```

| Field | Required | Rules |
| --- | --- | --- |
| `transferId` | yes | UUID grouping every chunk of one image. |
| `mimeType` | yes | `image/png` or `image/jpeg`. |
| `width` / `height` | yes | Pixel dimensions after any sender-side downscale. `1`–`4096`. |
| `sha256` | yes | SHA-256 of the **full** decoded image bytes. |
| `byteLength` | yes | Full decoded size. `1`–`8388608` (8 MiB). |
| `chunkIndex` | yes | Zero-based index. |
| `chunkCount` | yes | `1`–`16`. MUST equal `ceil(byteLength / 524288)` when chunks are `524288` bytes, or `1` when the image fits in one chunk. |
| `chunkSha256` | yes | SHA-256 of **this chunk’s** decoded bytes. |
| `chunkByteLength` | yes | Decoded size of this chunk. `1`–`524288`. |
| `data` | yes | Standard Base64 of this chunk. |
| `originApp` / `sensitive` | no | Same meaning as `clipboard.update`. |

Senders MUST downscale so both dimensions are ≤ the negotiated max dimension and the encoded bytes are ≤ the negotiated max image size. Prefer PNG when the source is PNG and still fits; otherwise JPEG.

Receivers:

1. Reject the chunk (`clipboard.ack` `rejected`) on schema, MIME, size, Base64, or chunk-hash failure.
2. Buffer chunks by `transferId` until `chunkCount` unique indexes arrive.
3. Concatenate in index order, then verify full `sha256` and `byteLength`. Mismatch → `hash_mismatch` / `byte_length_mismatch` and drop the buffer. The assembled bytes MUST match the declared MIME magic (`image/png` or `image/jpeg`); otherwise reject `unsupported_mime`. Receivers SHOULD cap in-flight `transferId` buffers (for example 4) and evict the oldest incomplete transfer.
4. Apply LWW using the **first** chunk’s envelope `timestamp` and `sourceDeviceId`, with stamp identity = full image `sha256`.
5. Write the image to the system clipboard. Loop prevention uses the image `sha256` as `lastRemoteAppliedHash`.
6. Ack each chunk. Intermediate chunks MAY ack `applied` once buffered; the final assembled image acks `applied` or `duplicate`.

Single-chunk images (`chunkCount == 1`) MUST have `chunkSha256 == sha256` and `chunkByteLength == byteLength`.

### 6.7 Progress and `clipboard.image.cancel`

Progress is local: `chunksCompleted / chunkCount`. Either peer MAY cancel an in-flight transfer:

```json
{
  "transferId": "550e8400-e29b-41d4-a716-446655440099",
  "reason": "user_cancelled"
}
```

Receivers MUST drop the matching buffer and MUST NOT write a partial image. Senders MUST stop emitting further chunks for that `transferId`. Unknown `transferId` is ignored. `reason` is an optional snake_case token (`user_cancelled`, `too_large`, `timeout`).

---

## 7. Pairing and authentication

Pairing proves that a human who can see the Mac also controls the phone. Tailscale already proves both nodes are on the same tailnet.

### 7.1 Pairing code and QR payload

The host generates a cryptographically random **6-digit** code (`000000`–`999999`, including leading zeros) with TTL **300 seconds**. Display it in the menu bar UI and as a QR code.

QR / deep-link payload (JSON, UTF-8):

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

URI form (optional, same data):

```
macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111
```

`host` MUST be a MagicDNS name (`*.ts.net`), a CGNAT IPv4 literal in `100.64.0.0/10` (`100.64.0.0`–`100.127.255.255`, each octet `0`–`255`), or a Tailscale IPv6 ULA (`fd7a:115c:a1e0::/48`). Addresses such as `100.63.0.10`, `100.128.0.10`, or `100.64.0.999` are invalid. LAN hostnames and public IPs are invalid in v1.

Android clients pairing over cleartext MUST use the MagicDNS form. See [§3](#3-transport).

### 7.2 Pairing request

`POST /v1/pair`:

```json
{
  "pairingCode": "482917",
  "deviceId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "deviceName": "My Phone",
  "platform": "android",
  "appVersion": "0.1.0"
}
```

### 7.3 Pairing response

```json
{
  "deviceToken": "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA",
  "peerDeviceId": "11111111-1111-4111-8111-111111111111",
  "peerDeviceName": "My Mac",
  "protocolVersion": 1,
  "wsUrl": "ws://my-mac.tailnet.ts.net:17490/v1/ws"
}
```

`wsUrl` MUST target a Tailscale host: MagicDNS `*.ts.net`, IPv4 in `100.64.0.0/10` with each octet `0`–`255`, or IPv6 in `fd7a:115c:a1e0::/48` (bracketed in the URL). Public DNS names, LAN IPs, and non-Tailscale hosts are invalid. Path MUST be `/v1/ws`. Android cleartext `ws://` REQUIRES a MagicDNS host; `wss://` on `*.ts.net` is also valid.

`deviceToken` is an opaque, high-entropy (≥128 bits) secret. Prefix `macroid_` is recommended so log scanners can redact it. Store it in the platform keystore / Keychain, **never** in source control, screenshots, or issue trackers.

The example token above is **fake** and MUST NOT be used in production.

### 7.4 Bearer auth

After pairing, every authenticated HTTP request and the WebSocket upgrade MUST include:

```
Authorization: Bearer <deviceToken>
```

WebSocket upgrades MUST use this header only. Query-string tokens are forbidden.

Unknown, revoked, or malformed tokens → **401**.

### 7.5 Optional HMAC

v1 clients MAY also send:

```
X-Macroid-Timestamp: 2026-12-19T13:00:00.000Z
X-Macroid-Signature: HMAC-SHA256=<base64url>
```

Canonical string (UTF-8):

```
v1.{timestamp}.{METHOD}.{path}.{sha256_hex(body)}
```

Empty body hashes the empty string. HMAC key is the raw `deviceToken` UTF-8 bytes. Hosts MAY require HMAC in a later minor version; v1 hosts MUST accept Bearer-only.

---

## 8. Heartbeats

Either peer MAY send `ping`. The other MUST reply with `pong` echoing the same `nonce`.

`ping` payload:

```json
{
  "nonce": "33333333-3333-4333-8333-333333333333",
  "sentAt": "2026-12-19T13:00:00.000Z"
}
```

`pong` payload:

```json
{
  "nonce": "33333333-3333-4333-8333-333333333333",
  "sentAt": "2026-12-19T13:00:00.015Z"
}
```

Recommended interval: **15s**. If no `pong` (or any other valid envelope) arrives for **45s**, close `4408` and reconnect with exponential backoff (1s, 2s, 4s, … cap 30s).

---

## 9. Notification mirroring

v1.3 ships **Android → macOS** mirroring first. macOS → Android notification capture is out of scope.

Mirroring is **opt-in**. Android MUST NOT start a `NotificationListenerService` session until the user enables Notification Mirroring **and** grants Notification Access. Message bodies are **redacted by default**.

### 9.1 `notification.post`

Android sends this when a posted notification should appear on the Mac.

```json
{
  "key": "0|com.example.chat|1|null|10001",
  "packageName": "com.example.chat",
  "appName": "Example Chat",
  "title": "New message",
  "text": "Notification content hidden",
  "redacted": true,
  "actions": [
    { "id": "0", "title": "Reply" }
  ],
  "postedAt": "2026-12-19T13:00:00.000Z"
}
```

| Field | Required | Rules |
| --- | --- | --- |
| `key` | yes | Stable OS identity. Android MUST use `StatusBarNotification.key`. 1–512 characters. |
| `packageName` | yes | Source application id. |
| `appName` | yes | User-visible app label. |
| `title` | yes | May be empty. Max 512 characters. |
| `text` | yes | Body. Max 4096 characters. When `redacted` is `true`, senders MUST use `Notification content hidden` (`constants.json` → `redactedNotificationText`). |
| `redacted` | yes | `true` unless the user enabled full notification text. |
| `actions` | no | Up to 8 `{ id, title }` entries. `id` is stable for that `key` while the notification is posted. |
| `postedAt` | no | RFC 3339 timestamp of the original post. |

Receivers MUST ignore posts whose `key` is empty. Ongoing / foreground-service notifications, lock-screen-secret (`VISIBILITY_SECRET`), local-only (`FLAG_LOCAL_ONLY`), group-summary (`FLAG_GROUP_SUMMARY`), and Macroid’s own notifications MUST NOT be forwarded.

Logging: NEVER log `title`, `text`, or `replyText`. Log `type`, envelope `id`, `key`, and `packageName` only.

### 9.2 `notification.dismiss`

Either peer MAY send this when a mirrored notification is removed.

```json
{
  "key": "0|com.example.chat|1|null|10001"
}
```

- Android → Mac: the phone notification was dismissed or cancelled.
- Mac → Android: the user dismissed the Mac banner. Android MUST cancel the matching notification if it is still posted.

Implementations MUST suppress the echo: a dismiss applied because of an inbound `notification.dismiss` MUST NOT be re-sent.

### 9.3 `notification.action`

The Mac sends this when the user activates a mirrored action.

```json
{
  "key": "0|com.example.chat|1|null|10001",
  "actionId": "0",
  "replyText": "On my way"
}
```

| Field | Required | Rules |
| --- | --- | --- |
| `key` | yes | Same key as the original `notification.post`. |
| `actionId` | yes | Matches an `actions[].id` from that post. |
| `replyText` | no | Remote-input text when the action accepts a reply. Max 4096 characters. |

Android MUST invoke the matching `PendingIntent` only if that notification and action are still present. Missing keys or actions are ignored. Remote input MUST be filled only when the action declared `RemoteInput`s.

---

## 10. Quick actions

Quick actions let the paired phone ask the Mac to perform a **fixed catalog** operation. Quick actions carry **no** arbitrary command string and no AppleScript payload. A separate opt-in phone terminal is specified in [§14](#14-phone-terminal).

A feature is enabled only when **both** `device.hello` messages advertise `action.invoke`. The Mac MUST still default-deny every catalog action until the user grants it in Settings.

### 10.1 Catalog

| `action` | Arguments | Effect on the Mac |
| --- | --- | --- |
| `lock_mac` | none | Lock the login session / screen. |
| `pause_media` | none | Send the system play/pause media key. |
| `open_url` | `args.url` — absolute `http://` or `https://` URL | Open the URL in the default browser. |
| `toggle_mute` | none | Toggle mute on the default output device. |

Unknown `action` values MUST NOT be executed. The host replies `action.result` with `status: "unsupported"`.

### 10.2 `action.invoke`

```json
{
  "action": "open_url",
  "args": {
    "url": "https://example.com/docs"
  }
}
```

| Field | Required | Rules |
| --- | --- | --- |
| `action` | yes | One of `lock_mac`, `pause_media`, `open_url`, `toggle_mute`. |
| `args` | for `open_url` | Object. Other catalog actions MAY omit `args` or send `{}`. |
| `args.url` | for `open_url` | Absolute URL whose scheme is `http` or `https` (lowercase on the wire). Maximum 2048 characters. |

`open_url` MUST reject every other scheme, including `file:`, `javascript:`, `ssh:`, and custom schemes such as `macroid:`. Hosts MUST validate the URL again before calling `NSWorkspace` (or equivalent), even if the payload already passed schema checks.

### 10.3 Allowlist (normative)

The Mac stores a per-action allowlist. Defaults are **deny**. An inbound `action.invoke` for a catalog action that the user has not granted MUST return `action.result` with `status: "denied"` and MUST NOT run the handler.

### 10.4 `action.result`

```json
{
  "messageId": "550e8400-e29b-41d4-a716-446655440210",
  "action": "lock_mac",
  "status": "ok"
}
```

| Field | Rules |
| --- | --- |
| `messageId` | Envelope `id` of the `action.invoke` being answered. |
| `action` | Catalog name, or the unknown name that was requested. |
| `status` | `ok`, `denied`, `unsupported`, `invalid_argument`, or `failed`. |
| `error` | Optional stable snake_case token (`not_allowlisted`, `unknown_action`, `invalid_url`, `handler_failed`). |

| `status` | Meaning |
| --- | --- |
| `ok` | The allowlisted handler ran. |
| `denied` | Catalog action, but the user has not granted it. |
| `unsupported` | Action is not in the catalog, or `action.invoke` was not negotiated. |
| `invalid_argument` | Payload/schema failure, missing `url`, or disallowed URL scheme. |
| `failed` | Handler ran and the OS reported an error. |

Receivers of `action.invoke` SHOULD reply within **5 seconds**. Missing results are not retried automatically.

---

## 11. Extensibility

New features MUST:

1. Use a new `type` under a dedicated namespace (`file.drop.offer`, `notification.post`, …).
2. Advertise a new capability token in `device.hello`.
3. Register a namespace handler on the shared `MessageRouter` (see [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md)); do not add a second socket or a single global `onEnvelope` closure.
4. Add a JSON Schema under `protocol/schemas/` and golden vectors under `tests/protocol/vectors/`.
5. Bump `protocolVersion` only for **breaking** envelope changes. Additive types keep `version: 1`.

v1 peers ignore unknown types, unknown capabilities, and unknown **payload** fields. They reject unknown **envelope** fields. Known types such as `action.invoke` still produce a typed `action.result` when the payload is understood.

### 11.1 Reserved binary / chunk framing

v1 uses JSON **text** frames only. Binary WebSocket frames remain reserved. Receiving a binary frame is a protocol error (`4400`).

v1.2 file drop does **not** use binary frames. Control messages and chunk payloads are JSON envelopes on the existing WebSocket (see [§12](#12-file-drop)). Do not introduce a cloud bucket or Tailscale Funnel.

---

## 12. File drop

AirDrop-like send of one file to the paired peer over the existing WebSocket. Both peers MUST advertise capability `file.drop`. Transfers stay on the tailnet. There is no cloud bucket and no Tailscale Funnel.

The receiver MUST obtain explicit user confirmation (filename, size, sender) before writing any bytes. Decline with `file.drop.accept` `{ accepted: false }`.

### 12.1 Flow

```
sender                         receiver
  |  file.drop.offer             |
  |----------------------------->|
  |  file.drop.accept            |
  |<-----------------------------|
  |  file.drop.chunk  (repeat)   |
  |----------------------------->|
  |  file.drop.complete          |
  |----------------------------->|
```

Either peer MAY send `file.drop.cancel` at any time. On cancel or checksum failure the receiver MUST delete the temporary file.

### 12.2 `file.drop.offer`

```json
{
  "transferId": "11111111-1111-4111-8111-111111111101",
  "filename": "hello.txt",
  "byteLength": 5,
  "sha256": "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
  "mimeType": "text/plain",
  "chunkSize": 262144
}
```

| Field | Rules |
| --- | --- |
| `transferId` | UUID minted by the sender. Resume reuses the same id. |
| `filename` | Single path segment, 1–255 UTF-8 bytes. No `/`, `\`, control characters, or leading dots. |
| `byteLength` | Full file size. `0` is allowed. Max `268435456`. |
| `sha256` | Lowercase hex SHA-256 of the **entire file**. |
| `mimeType` | Optional IANA media type. |
| `chunkSize` | Sender’s preferred raw chunk size. Default `262144`. Max `524288`. |

Receivers MUST sanitize `filename` again before saving: strip path components, strip leading dots, reject `.`, `..`, traversal, and hidden control characters, and keep the saved name within 255 UTF-8 bytes including any collision suffix. Save under a collision-safe name in the platform Downloads location. The resolved destination MUST stay inside that Downloads directory.

### 12.3 `file.drop.accept`

```json
{
  "transferId": "11111111-1111-4111-8111-111111111101",
  "accepted": true,
  "resumeOffset": 0
}
```

| Field | Rules |
| --- | --- |
| `accepted` | `true` to receive; `false` to decline. |
| `resumeOffset` | Byte offset the sender MUST start from. `0` starts a new file. MUST be `<=` offer `byteLength`. Decline MUST send `0`. |
| `reason` | Optional snake_case token (`user_declined`, `too_large`, `invalid_filename`, `busy`). |

If a partial file for the same `transferId`, `sha256`, and `byteLength` already exists, the receiver SHOULD set `resumeOffset` to the bytes already stored.

### 12.4 `file.drop.chunk`

```json
{
  "transferId": "11111111-1111-4111-8111-111111111101",
  "index": 0,
  "offset": 0,
  "byteLength": 5,
  "sha256": "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
  "data": "aGVsbG8="
}
```

| Field | Rules |
| --- | --- |
| `index` | Zero-based chunk index from the start of the file (`offset / chunkSize` when aligned). |
| `offset` | Absolute byte offset. MUST equal the receiver’s current length. |
| `byteLength` | Raw (decoded) size. MUST equal `len(base64decode(data))`. Max `524288`. |
| `sha256` | SHA-256 of the **raw chunk bytes**. |
| `data` | Standard Base64 (RFC 4648) of the raw bytes. |

Chunks MUST be sent in order. A hash or offset mismatch MUST abort the transfer, send `file.drop.cancel`, and delete the temp file. Empty files send no chunks.

The encoded JSON frame MUST stay within `maxFrameBytes` (2.5 MiB).

### 12.5 `file.drop.complete`

```json
{
  "transferId": "11111111-1111-4111-8111-111111111101",
  "sha256": "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
  "byteLength": 5
}
```

The receiver MUST verify `byteLength` and SHA-256 against the assembled file **and** the original offer. On mismatch, reject, delete the temp file, and do not publish to Downloads.

### 12.6 `file.drop.cancel`

```json
{
  "transferId": "11111111-1111-4111-8111-111111111101",
  "reason": "user_cancelled"
}
```

Unknown `transferId` is ignored. After cancel, neither peer sends further chunks for that id.

### 12.7 Resume

On WebSocket reconnect, a sender with an unfinished outbound transfer SHOULD re-send `file.drop.offer` with the same `transferId`. The receiver, after user confirmation (or if the user already accepted this transfer), replies with `resumeOffset`. The sender continues from that offset.

### 12.8 `file.drop.ack`

After the receiver verifies `file.drop.complete` and saves the file, it SHOULD send:

```json
{
  "transferId": "11111111-1111-4111-8111-111111111101",
  "filename": "hello.txt"
}
```

The sender uses this to show that the peer received the file. Peers that omit the ack still complete the transfer; the sender MAY fall back to “Sent” after a short wait. Unknown `transferId` is ignored.

### 12.9 File browse

Both peers MUST advertise `file.browse`. The Mac MAY send `file.list` with a relative `path` (`""` is the phone root). The phone replies with `file.list.result`. Paths MUST reject `..`, absolute paths, and backslashes. The phone exposes only `Downloads`, `Documents`, `Pictures`, and `Movies`.

To download, the Mac sends `file.pull` with a file path. The phone then starts a normal `file.drop.offer` for that file. Because the Mac user already chose Download, the Mac MAY accept that matching offer without a second prompt. Phone-initiated offers still require the existing Mac accept/decline confirmation. Phone-side inbound drops still require the existing phone accept/decline confirmation.

### 12.10 File manage

Both peers MUST advertise `file.manage`. The Mac MAY send `file.rename` with `path` and `newName`, or `file.delete` with `path`. The phone MUST reject the four roots, traversal, and absolute paths. The phone replies with `file.mutate.result`. The Mac MUST confirm with the user before sending `file.delete`.

---

## 13. Screen view

Streaming of the Mac display to the paired phone. Both peers MUST advertise capability `screen.view`. Frames stay on the existing authenticated WebSocket. Screen view by itself is view-only. Pointer and keyboard control is a separate opt-in feature ([§15](#15-screen-control)). The phone terminal is a separate feature ([§14](#14-phone-terminal)).

The host MUST require a valid pairing Bearer token on `/v1/ws` before any `screen.*` message is accepted. The Mac user MUST opt in with **Allow screen view**, which is off by default. If screen view is off, the host MUST reply `screen.status` `{ "state": "unavailable", "reason": "disabled_on_host" }` and MUST NOT request Screen Recording permission or start capture. Capture MUST NOT start until the phone sends `screen.start`. The host MUST stop capture when it receives `screen.stop`, the session disconnects, the phone unpairs, the Mac user turns screen view off, or the Mac user presses **Stop viewing**. After a reconnect, the phone SHOULD send `screen.start` again only while its screen viewer is still open and the host has not already stopped the stream. The phone MUST NOT send `screen.start` to resume capture while the app is backgrounded, the viewer is closed, or the Mac user has pressed **Stop viewing** or turned screen view off.

macOS Screen Recording permission is required after the host user has opted in. If it is missing, the host MUST request it and MUST reply `screen.status` with `state: "permission_required"` until capture succeeds. The host MUST NOT send frames while permission is missing.

### 13.1 Flow

```
phone                          Mac
  |  screen.start                |
  |----------------------------->|
  |  screen.status               |
  |<-----------------------------|
  |  screen.frame  (repeat)      |
  |<-----------------------------|
  |  screen.stop                 |
  |----------------------------->|
  |  screen.status stopped       |
  |<-----------------------------|
```

### 13.2 `screen.start`

```json
{
  "maxWidth": 1280,
  "maxHeight": 1280,
  "maxFps": 3,
  "quality": 55
}
```

All fields are optional. Missing values use the defaults in `constants.json`. The host MUST clamp to the protocol maxima.

### 13.3 `screen.stop`

Empty payload `{}`. Unknown or already-stopped streams are ignored. The host SHOULD reply `screen.status` `{ "state": "stopped" }`.

### 13.4 `screen.status`

```json
{
  "state": "permission_required",
  "reason": "screen_recording_denied"
}
```

| `state` | Meaning |
| --- | --- |
| `streaming` | Capture is running. `width` and `height` SHOULD be the current frame size. |
| `stopped` | Capture is not running. |
| `permission_required` | macOS Screen Recording is not granted. |
| `unavailable` | Capture cannot start (no display, capability missing, screen view disabled on the host, or host error). |
| `error` | Capture started and then failed. The host MUST stop the stream after sending this state. |

`reason` is an optional snake_case token (`screen_recording_denied`, `no_display`, `capability_missing`, `disabled_on_host`, `capture_failed`).

### 13.5 `screen.frame`

```json
{
  "frameId": "550e8400-e29b-41d4-a716-446655440301",
  "mimeType": "image/jpeg",
  "width": 1,
  "height": 1,
  "sha256": "9650f149d622055c4b495e65e9148ebfc5e61b1bb00e83538e76afe48c496eaf",
  "byteLength": 134,
  "data": "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA="
}
```

| Field | Rules |
| --- | --- |
| `frameId` | UUID minted by the host for this frame. |
| `mimeType` | `image/jpeg` only. |
| `width` / `height` | Pixel size after downscale. `1`–`1920`. |
| `sha256` | SHA-256 of the decoded JPEG bytes. |
| `byteLength` | Decoded JPEG size. `1`–`1572864`. |
| `data` | Standard Base64 of the JPEG. |

The encoded JSON frame MUST stay within `maxFrameBytes` (2.5 MiB). Receivers MUST drop a frame whose hash, length, MIME, or JPEG magic (`FF D8 FF`) does not match. Frame `data` MUST NOT be logged.

---

## 14. Phone terminal

The paired phone can type a command, see stdout/stderr, and stop a running command. Both peers MUST advertise capability `terminal.shell`. Messages stay on the existing authenticated WebSocket. This is **not** remote click or keyboard control of the Mac GUI. Pointer and keyboard control is specified in [§15](#15-screen-control).

The host MUST require a valid pairing Bearer token on `/v1/ws` before any `terminal.*` message is accepted. Unpaired tailnet peers MUST receive **401** and MUST NOT start a shell. The Mac MUST default-deny the phone terminal until the user enables **Allow phone terminal** in Settings. While it is disabled, the host MUST reply `terminal.status` with `state: "permission_required"` and `reason: "terminal_disabled"` and MUST NOT spawn a process.

Commands run in a real login shell (`/bin/zsh -lc` on macOS, falling back to `/bin/sh -c`) as the Macroid process user. The host MUST keep a session working directory that starts at that user’s home. Each command MUST run in the current session directory, and a successful `cd` MUST update that directory for later commands. The host MUST reset the session directory to home on WebSocket disconnect, unpair, or when **Allow phone terminal** is turned off. One command MAY run at a time. A second `terminal.run` while a command is running MUST be rejected with `state: "unavailable"` and `reason: "busy"`.

The host MUST stop the running process on `terminal.stop`, WebSocket disconnect, or unpair. Leaving the phone terminal screen MUST NOT stop a running command.

This runner MUST NOT answer interactive prompts. Command text, output, and phone command history MUST NOT be logged. Phone command history MUST stay in memory for the app session and MUST NOT be persisted.



### 14.1 Flow

```
phone                          Mac
  |  terminal.run                |
  |----------------------------->|
  |  terminal.status running     |
  |<-----------------------------|
  |  terminal.output  (repeat)   |
  |<-----------------------------|
  |  terminal.status finished    |
  |<-----------------------------|
```

The phone MAY send `terminal.stop` at any time while a command is running.

### 14.2 `terminal.run`

```json
{
  "commandId": "550e8400-e29b-41d4-a716-446655440401",
  "command": "uname -a"
}
```

| Field | Rules |
| --- | --- |
| `commandId` | UUID minted by the phone for this command. |
| `command` | Shell command text. 1–4096 characters. MUST NOT be empty or whitespace-only. MUST NOT contain NUL. |

The host MUST reject a command that fails these checks with `terminal.status` `{ "state": "error", "reason": "invalid_command" }` and MUST NOT spawn a process.

### 14.3 `terminal.stop`

```json
{
  "commandId": "550e8400-e29b-41d4-a716-446655440401"
}
```

`commandId` is optional. When present, the host MUST stop only that command. When omitted, the host MUST stop the current command if one is running. Unknown or already-finished ids are ignored. After a successful stop the host SHOULD reply `terminal.status` `{ "state": "stopped" }`.

### 14.4 `terminal.output`

```json
{
  "commandId": "550e8400-e29b-41d4-a716-446655440401",
  "stream": "stdout",
  "seq": 0,
  "text": "Darwin\n"
}
```

| Field | Rules |
| --- | --- |
| `commandId` | Matches the `terminal.run` that started the command. |
| `stream` | `stdout` or `stderr`. |
| `seq` | Zero-based chunk index, incremented per command across both streams. |
| `text` | UTF-8 chunk. Max 8192 characters. |

The host SHOULD stream output as it is produced. Combined stdout+stderr for one command MUST be capped at 524288 UTF-8 bytes (`maxTerminalOutputBytes`). After the cap, the host MUST stop sending further `terminal.output` for that command and MAY append a final stderr chunk noting truncation. The process MAY keep running until it exits or is stopped.

### 14.5 `terminal.status`

```json
{
  "commandId": "550e8400-e29b-41d4-a716-446655440401",
  "state": "finished",
  "exitCode": 0,
  "cwd": "/Users/example"
}
```

| `state` | Meaning |
| --- | --- |
| `idle` | No command is running. Used to publish the session working directory. |
| `running` | The shell process started. |
| `finished` | The process exited 0. `exitCode` SHOULD be `0`. |
| `failed` | The process exited non-zero. `exitCode` SHOULD be the exit status. |
| `stopped` | The phone, disconnect, or unpair stopped the process. |
| `permission_required` | The user has not enabled the phone terminal on the Mac. |
| `unavailable` | Capability missing, session inactive, or another command is already running. |
| `error` | The shell could not start, or the command was invalid. |

`reason` is an optional snake_case token (`terminal_disabled`, `capability_missing`, `busy`, `invalid_command`, `shell_unavailable`, `session_inactive`).

`cwd` is the optional host session working directory after this status, 1–4096 characters. The host SHOULD include `cwd` on every `terminal.status`. The phone SHOULD show that directory.

---

## 15. Screen control

Pointer and keyboard control of the Mac from the paired phone, using the existing `screen.view` stream. Both peers MUST advertise capability `screen.control`. Messages stay on the existing authenticated WebSocket. The host MUST NOT open a second port or transport.

The host MUST require a valid pairing Bearer token on `/v1/ws` before any `screen.control`, `screen.pointer`, or `screen.key` message is accepted. Unpaired tailnet peers MUST receive **401** and MUST NOT inject input.

The Mac user MUST opt in with **Allow screen control**, which is off by default. If screen control is off, the host MUST reply `screen.control.status` `{ "state": "unavailable", "reason": "disabled_on_host" }` and MUST NOT request Accessibility permission or inject input. Screen view MAY still stream when control is off.

macOS Accessibility permission is required after the host user has opted in. If it is missing, the host MUST request it and MUST reply `screen.control.status` with `state: "permission_required"` and `reason: "accessibility_denied"` until injection can succeed. The host MUST NOT inject pointer or keyboard events while permission is missing.

Control MUST require an active `screen.view` stream from the same paired session. If the stream is not running, the host MUST reply `unavailable` / `screen_not_streaming` and MUST ignore `screen.pointer` and `screen.key`. Opening the viewer MUST stay look-only: the phone MUST NOT send `screen.control` `{ "enabled": true }` until the user turns on Control. The phone MAY send `{ "enabled": false }` to pause control while the stream continues. The host MUST stop control when it receives `screen.control` `{ "enabled": false }`, `screen.stop`, the session disconnects, the phone unpairs, the Mac user turns screen control or screen view off, the Mac user presses **Stop control**, or the Mac user presses **Stop viewing**. **Stop control** MUST leave the stream running as view-only.

Pointer `x` and `y` are normalized to the viewed main display: `0` is the left/top edge and `1` is the right/bottom edge. The host MUST map those values onto the same display the stream captures.

Key `text` and `key` values MUST NOT be logged.

### 15.1 Flow

```
phone                          Mac
  |  screen.start                |
  |----------------------------->|
  |  screen.status streaming     |
  |<-----------------------------|
  |  (look-only until Control)   |
  |  screen.control enabled      |
  |----------------------------->|
  |  screen.control.status ready |
  |<-----------------------------|
  |  screen.pointer / screen.key |
  |----------------------------->|
  |  screen.control disabled     |
  |----------------------------->|
  |  screen.control.status       |
  |<-----------------------------|
  |  screen.status streaming     |
  |<-----------------------------|
```

### 15.2 `screen.control`

```json
{
  "enabled": true
}
```

`enabled: true` asks the host to start accepting pointer and keyboard events. `enabled: false` stops control. The host SHOULD reply `screen.control.status`.

### 15.3 `screen.control.status`

```json
{
  "state": "permission_required",
  "reason": "accessibility_denied"
}
```

| `state` | Meaning |
| --- | --- |
| `ready` | Control is active. The host will inject valid pointer and key events. |
| `stopped` | Control is not active. |
| `permission_required` | macOS Accessibility is not granted. |
| `unavailable` | Control cannot start (opt-in off, capability missing, screen view disabled, stream not running, or host error). |
| `error` | Control started and then failed. |

`reason` is an optional snake_case token (`disabled_on_host`, `accessibility_denied`, `capability_missing`, `screen_view_disabled`, `screen_not_streaming`, `session_inactive`, `injection_failed`).

### 15.4 `screen.pointer`

```json
{
  "action": "click",
  "x": 0.42,
  "y": 0.31,
  "button": "left",
  "clickCount": 1
}
```

| Field | Rules |
| --- | --- |
| `action` | `move`, `down`, `up`, `click`, or `scroll`. |
| `x` / `y` | Normalized display coordinates. Inclusive `0`–`1`. |
| `button` | Optional. `left`, `right`, or `middle`. Default `left`. |
| `clickCount` | Optional. `1`–`3`. Default `1`. Used with `click`, `down`, and `up`. |
| `deltaX` / `deltaY` | Optional scroll deltas. Each MUST be in `-100`–`100`. Used with `scroll`. |

The host MUST ignore a pointer event that fails these checks. The host SHOULD drop excess `move` events rather than stall the screen stream.

### 15.5 `screen.key`

```json
{
  "action": "press",
  "key": "Enter",
  "modifiers": ["command"]
}
```

| Field | Rules |
| --- | --- |
| `action` | `down`, `up`, or `press` (`press` is down then up). |
| `key` | Optional named key or single character. 1–32 characters. Examples: `a`, `Enter`, `Backspace`, `Tab`, `Escape`, `ArrowLeft`. |
| `text` | Optional Unicode text to type. 1–256 characters. Used for phone IME input. |
| `modifiers` | Optional unique list of `shift`, `control`, `option`, `command`. |

At least one of `key` or `text` MUST be present. The host MUST ignore a key event that fails these checks.

Plain typing SHOULD use `text` so the host can inject Unicode. When `command` or `control` is present, a printable `key` SHOULD be injected with the ANSI virtual key code so shortcuts such as Command-C work. Named keys keep their layout-independent virtual key codes.

---

## 16. Implementation notes

- JSON: UTF-8, no BOM, `application/json` for HTTP.
- UUID: lowercase, RFC 4122 variant; version 4 recommended.
- Timestamps: senders emit UTC with a `Z` suffix (golden vectors use fractional seconds, e.g. `.000Z`). Receivers MUST accept fractional and non-fractional seconds and `+00:00`.
- SHA-256: lowercase hex, 64 characters.
- Clipboard empty string is a valid update (user cleared clipboard); hosts MAY debounce empty updates by 300ms to avoid spam.
- Logging: NEVER log clipboard `text`, `html`, `rtf`, notification `title` / `text` / `replyText`, `deviceToken`, `pairingCode`, image/file chunk `data`, screen frame `data`, terminal `command`, terminal output `text`, phone terminal history, `screen.key` `key` / `text`, or typed characters. Log `sha256`, `byteLength`, `id`, `type`, notification `key`, `packageName`, `transferId`, `frameId`, and `commandId` only.

---

## 17. Schema index

| File | Validates |
| --- | --- |
| [`envelope.json`](schemas/envelope.json) | WebSocket envelope |
| [`device.hello.json`](schemas/device.hello.json) | Hello payload |
| [`clipboard.update.json`](schemas/clipboard.update.json) | Clipboard payload |
| [`clipboard.image.json`](schemas/clipboard.image.json) | Image chunk payload |
| [`clipboard.image.cancel.json`](schemas/clipboard.image.cancel.json) | Image transfer cancel |
| [`clipboard.ack.json`](schemas/clipboard.ack.json) | Ack payload |
| [`clipboard.request.json`](schemas/clipboard.request.json) | Request payload |
| [`notification.post.json`](schemas/notification.post.json) | Notification post payload |
| [`notification.dismiss.json`](schemas/notification.dismiss.json) | Notification dismiss payload |
| [`notification.action.json`](schemas/notification.action.json) | Notification action payload |
| [`action.invoke.json`](schemas/action.invoke.json) | Quick-action invoke payload |
| [`action.result.json`](schemas/action.result.json) | Quick-action result payload |
| [`ping.json`](schemas/ping.json) | Ping payload |
| [`pong.json`](schemas/pong.json) | Pong payload |
| [`pairing.qr.json`](schemas/pairing.qr.json) | QR / bootstrap payload |
| [`pairing.request.json`](schemas/pairing.request.json) | `POST /v1/pair` body |
| [`pairing.response.json`](schemas/pairing.response.json) | Pairing success body |
| [`health.json`](schemas/health.json) | `GET /v1/health` body |
| [`file.drop.offer.json`](schemas/file.drop.offer.json) | File drop offer |
| [`file.drop.accept.json`](schemas/file.drop.accept.json) | Accept, decline, or resume |
| [`file.drop.chunk.json`](schemas/file.drop.chunk.json) | Base64 chunk |
| [`file.drop.complete.json`](schemas/file.drop.complete.json) | Full-file checksum |
| [`file.drop.cancel.json`](schemas/file.drop.cancel.json) | Cancel in-flight drop |
| [`screen.start.json`](schemas/screen.start.json) | Start Mac screen stream |
| [`screen.stop.json`](schemas/screen.stop.json) | Stop Mac screen stream |
| [`screen.status.json`](schemas/screen.status.json) | Stream / permission state |
| [`screen.frame.json`](schemas/screen.frame.json) | JPEG screen frame |
| [`terminal.run.json`](schemas/terminal.run.json) | Run a Mac shell command |
| [`terminal.stop.json`](schemas/terminal.stop.json) | Stop a running command |
| [`terminal.output.json`](schemas/terminal.output.json) | stdout/stderr chunk |
| [`terminal.status.json`](schemas/terminal.status.json) | Command / permission state |
| [`screen.control.json`](schemas/screen.control.json) | Start or stop Mac screen control |
| [`screen.control.status.json`](schemas/screen.control.status.json) | Control / permission state |
| [`screen.pointer.json`](schemas/screen.pointer.json) | Normalized pointer event |
| [`screen.key.json`](schemas/screen.key.json) | Keyboard event |
| [`file.drop.ack.json`](schemas/file.drop.ack.json) | Receiver saved the file |
| [`file.list.json`](schemas/file.list.json) | List a phone folder |
| [`file.list.result.json`](schemas/file.list.result.json) | Phone folder listing |
| [`file.pull.json`](schemas/file.pull.json) | Ask the phone to send a listed file |
| [`file.rename.json`](schemas/file.rename.json) | Ask the phone to rename a listed file |
| [`file.delete.json`](schemas/file.delete.json) | Ask the phone to delete a listed file |
| [`file.mutate.result.json`](schemas/file.mutate.result.json) | Phone rename/delete result |

Validate with:

```bash
python3 tests/protocol/validate.py
```
