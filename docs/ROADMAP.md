# Roadmap

v1 is **bidirectional UTF-8 clipboard sync** plus the pairing, capability, and transport foundation. Everything below is additive: new `type` values, new capability tokens, same envelope.

## v1 — Clipboard text (current)

- [x] Protocol envelope, schemas, golden vectors
- [x] Pairing (6-digit code / QR → device token)
- [x] `device.hello` capability negotiation
- [x] `clipboard.update` / `ack` / `request`
- [x] SHA-256 loop prevention
- [x] `ping` / `pong`
- [x] macOS NSPasteboard watcher/writer (`MacroidClipboard`)
- [x] macOS Tailscale-bound HTTP/WS host (`MacroidTransport`)
- [x] macOS Tailscale discovery (`MacroidDiscovery`)
- [x] macOS menu bar host wiring (`MacroidApp` + live server, Keychain tokens, clipboard LWW/ack)
- [x] Android ClipboardManager + foreground service (`clipboard` / `service`)
- [x] Android OkHttp client (`transport`)
- [x] Android discovery, QR parsing, and Compose UI
- [x] Optional Shizuku background Android → Mac clipboard watcher (opt-in; manual push remains the default)

## v1.1 — Clipboard media

- [x] `clipboard.image` with `image/png` / `image/jpeg`, size caps, downscaling
- [x] HTML / RTF as optional extra MIME alongside `text/plain`
- [x] Progress / cancellation for large payloads

Capability tokens: `clipboard.image`, `clipboard.html`.

## v1.2 — File drop

AirDrop-like send from Finder / Sharesheet to the paired peer:

- [x] `file.drop.offer` / `file.drop.accept` / `file.drop.chunk` / `file.drop.complete` / `file.drop.cancel`
- [x] Resume, checksums, user confirmation on the receiver
- [x] Default save locations (Downloads on Mac, Downloads/MediaStore on Android)
- [x] Capability token `file.drop` in `device.hello`

Stay on the existing WebSocket. Do not introduce a cloud bucket or Tailscale Funnel.

## v1.3 — Notification mirroring

- [x] `notification.post` / `notification.dismiss` / `notification.action`
- [x] Android `NotificationListenerService` → macOS banners
- [x] macOS → Android capture remains out of scope (Focus modes); Android→Mac shipped first
- [x] Redact message bodies unless the user enables “full notification text”

## v1.4 — Quick actions

- [x] `action.invoke` with a small catalog: “lock Mac”, “pause media”, “open URL”, “toggle mute”
- [x] Android Quick Settings tile and macOS menu extras
- [x] Explicit user-granted action allowlist (no silent remote shell)

## v1.5 — Screen view

- [x] `screen.start` / `screen.stop` / `screen.status` / `screen.frame`
- [x] Capability token `screen.view` in `device.hello`
- [x] Paired, Bearer-authenticated JPEG stream on the existing WebSocket
- [x] macOS Screen Recording permission request and missing-permission state
- [x] Mac **Allow screen view** opt-in, off by default, with a Stop viewing control
- [x] Android screen view opened from the connected home screen
- [x] Pinch-zoom, pan, landscape, and a reconnect resume while the viewer stays open
- [ ] Remote click / keyboard control

## v1.6 — Phone terminal

- [x] `terminal.run` / `terminal.stop` / `terminal.output` / `terminal.status`
- [x] Capability token `terminal.shell` in `device.hello`
- [x] Paired, Bearer-authenticated shell on the existing WebSocket
- [x] Mac default-deny until **Allow phone terminal** is enabled
- [x] Android terminal screen opened from the connected home screen
- [ ] Remote click / keyboard control

## Later

| Idea | Notes |
| --- | --- |
| Multi-peer | One Mac, several phones; still no mesh routing through Macroid |
| iOS client | Out of v1 scope; protocol is platform-tagged (`android` / `macos` only today) |
| Shared clipboard history | Local-only, opt-in, encrypted at rest |
| Required HMAC | Flip v1 optional HMAC to mandatory without changing the envelope |
| Tailscale LocalAPI on Android | Richer discovery than QR / manual host |
| Files as Tailscale Funnel | **Won’t do** — Funnel would expose Macroid to the Internet |

## Stability rules

- Additive message types keep `version: 1`.
- Unknown types are ignored.
- Breaking envelope changes require `version: 2` and a new schema directory.
- Every new type ships with JSON Schema + golden vectors in the same PR.
