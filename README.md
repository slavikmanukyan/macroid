# Macroid

**Peer-to-peer clipboard (and more) between Android and macOS — over Tailscale, with no cloud relay.**

[![CI](https://github.com/slavikmanukyan/macroid/actions/workflows/ci.yml/badge.svg)](https://github.com/slavikmanukyan/macroid/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Protocol](https://img.shields.io/badge/protocol-v1-informational.svg)](protocol/PROTOCOL.md)
[![macOS](https://img.shields.io/badge/macOS-14%2B-black.svg)](macos/)
[![Android](https://img.shields.io/badge/Android-10%2B-3DDC84.svg)](android/)

Macroid is an open-source companion that links an Android phone (for example a Galaxy S26 Ultra) to a Mac on the **same Tailscale tailnet**. Copy on the Mac and it appears on the phone automatically. On Android 10+, sending phone → Mac is an explicit push (tile, notification, share, or app focus) because the OS blocks background clipboard reads. An optional Shizuku mode can watch the clipboard in the background; the manual push paths stay available as the zero-setup default. File drop sends a user-confirmed file over the same WebSocket. Notification mirroring forwards Android notifications to the Mac, redacted by default. After pairing, the phone can open a Mac screen stream once the Mac user turns on **Allow screen view** (off by default) and grants macOS Screen Recording permission. Pointer and keyboard control stay off until the Mac user also turns on **Allow screen control** and grants Accessibility. The wire protocol is intentionally small, versioned, and extensible so later features can land as new message types — not as a rewrite. Clipboard images, HTML/RTF, allowlisted quick actions, and screen view already use that additive path.

Traffic stays on [Tailscale](https://tailscale.com/) WireGuard. There is **no Macroid cloud**, no account, and no clipboard content leaving your tailnet.

---

## Why this exists

Continuity features are excellent inside a single vendor garden. Macroid is for people who live on **Android + Mac** and already trust Tailscale as their private network. Pair once with a 6-digit code, then clipboard text syncs both ways with SHA-256 loop prevention so your own writes never echo forever.

## Architecture

```mermaid
flowchart LR
  subgraph android [Android]
    AC[Clipboard watcher]
    AT[OkHttp WebSocket client]
    AD[Discovery / QR]
  end
  subgraph ts [Tailscale WireGuard]
    TN["Tailnet CGNAT\n100.64.0.0/10"]
  end
  subgraph mac [macOS]
    MS[HTTP + WS host]
    MC[NSPasteboard]
    MD["tailscale status --json"]
  end
  AC <--> AT
  AT <--> TN
  TN <--> MS
  MS <--> MC
  AD --> TN
  MD --> TN
```

The **Mac** runs a small HTTP + WebSocket server bound only to the Tailscale interface (`/v1/health`, `/v1/pair`, `/v1/capabilities`, `/v1/ws`). The **phone** is the client. After pairing, every frame is a versioned envelope:

```json
{
  "version": 1,
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "type": "clipboard.update",
  "timestamp": "2026-12-19T13:00:00.000Z",
  "sourceDeviceId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "payload": { }
}
```

Full contract: [`protocol/PROTOCOL.md`](protocol/PROTOCOL.md). Deep dive: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Features

| Now | Next |
| --- | --- |
| Bidirectional UTF-8 clipboard sync | Multi-peer (more than one phone) |
| Image / HTML / RTF clipboard media | |
| Optional Shizuku background Android → Mac sync | |
| Device pairing (6-digit code + QR) | |
| File drop / AirDrop-style send | |
| Notification mirroring (Android → Mac, redacted by default) | |
| Allowlisted quick actions | |
| Mac screen stream | |
| Mac screen pointer and keyboard control | |
| Paired phone Mac terminal | |
| Capability negotiation (`device.hello`) | |
| SHA-256 loop prevention | |
| Heartbeats, health, Tailscale bind policy | |

See [`docs/ROADMAP.md`](docs/ROADMAP.md) for the full list.

## Security highlights

- **Zero cloud relays.** Packets go phone ↔ Mac on your tailnet.
- **Tailscale CGNAT / MagicDNS only.** Example hosts: `my-mac.tailnet.ts.net`, `100.64.0.10` (generic — not real nodes). LAN and public binds are rejected in production builds.
- **Pairing token + Bearer auth** after a short-lived 6-digit code. WebSocket upgrades use `Authorization: Bearer` only. Optional HMAC for later hardening.
- **Clipboard privacy:** password-manager bundle/package IDs are excluded; a `sensitive` flag can skip writing secrets. Details in [`docs/SECURITY.md`](docs/SECURITY.md).
- **Notification privacy:** mirroring is off by default. Message bodies stay hidden unless **Full notification text** is enabled.
- **Optional Shizuku auto-sync:** off by default. Setup notes: [`docs/SHIZUKU.md`](docs/SHIZUKU.md).
- **Phone terminal:** off by default. The paired phone can run Mac shell commands only after **Allow phone terminal** is enabled in Macroid Settings → Terminal. The phone shows the session working directory. Command history stays in memory for the app session.
- **Screen control:** off by default. Opening the Mac screen stays look-only until the phone turns on Control. The paired phone can click and type only after the Mac user confirms **Allow screen control** and grants Accessibility. **Stop control** on the Mac leaves the stream view-only.

## Quick start

1. Put the Mac and the phone on the **same tailnet**. Follow [`docs/TAILSCALE_SETUP.md`](docs/TAILSCALE_SETUP.md).
2. Build and run the macOS menu bar app (`macos/` — Swift Package, macOS 14+).
3. Build and install the Android app (`android/` — minSdk 29, targetSdk 35).
4. On the Mac, generate a pairing code. On the phone, scan the QR (or type the MagicDNS name + 6 digits).
5. Copy text on either device. It should appear on the other.
6. Optional: install [Shizuku](https://shizuku.rikka.app/download/), start it with Wireless Debugging, then enable **Automatic Background Sync (Shizuku)** in Macroid Settings. After a reboot, start Shizuku again unless you use root or Sui.

Until the platform agents land, the modules are **compilable skeletons** plus a **normative protocol**. Validate the contract from any machine:

```bash
python3 -m pip install -r tests/protocol/requirements.txt
python3 tests/protocol/validate.py
```

## Repository layout

| Path | What lives there | Typical owner |
| --- | --- | --- |
| [`protocol/`](protocol/) | v1 spec, JSON Schema (Draft 2020-12), constants | Architect / protocol |
| [`tests/protocol/`](tests/protocol/) | Golden vectors + `validate.py` | Architect / protocol |
| [`macos/Sources/MacroidProtocol`](macos/Sources/MacroidProtocol) | Codable models matching the schemas | macOS protocol |
| [`macos/Sources/MacroidClipboard`](macos/Sources/MacroidClipboard) | NSPasteboard + loop guard | macOS clipboard |
| [`macos/Sources/MacroidTransport`](macos/Sources/MacroidTransport) | HTTP/WS server & auth | macOS transport |
| [`macos/Sources/MacroidDiscovery`](macos/Sources/MacroidDiscovery) | Tailscale CLI / LocalAPI | macOS discovery |
| [`macos/Sources/MacroidActions`](macos/Sources/MacroidActions) | Allowlisted native quick-action handlers | macOS actions |
| [`macos/Sources/MacroidScreen`](macos/Sources/MacroidScreen) | ScreenCaptureKit JPEG capture for the paired screen view | macOS screen |
| [`macos/Sources/MacroidControl`](macos/Sources/MacroidControl) | Accessibility pointer and keyboard injection for paired screen control | macOS control |
| [`macos/Sources/MacroidApp`](macos/Sources/MacroidApp) | SwiftUI menu bar | macOS app |
| [`android/.../protocol`](android/app/src/main/java/dev/macroid/protocol) | Kotlinx Serialization models | Android protocol |
| [`android/.../transport`](android/app/src/main/java/dev/macroid/transport) | OkHttp WS + pairing client | Android transport |
| [`android/.../clipboard`](android/app/src/main/java/dev/macroid/clipboard) | ClipboardManager + loop guard | Android clipboard |
| [`android/.../discovery`](android/app/src/main/java/dev/macroid/discovery) | Peer / QR / manual host | Android discovery |
| [`android/.../service`](android/app/src/main/java/dev/macroid/service) | Foreground sync + QS tile | Android service |
| [`android/.../notifications`](android/app/src/main/java/dev/macroid/notifications) | Opt-in notification listener and mirroring | Android notifications |
| [`android/.../ui`](android/app/src/main/java/dev/macroid/ui) | Compose + Material 3 | Android UI |
| [`docs/`](docs/) | Architecture, security, Tailscale, roadmap | docs |
| [`.github/workflows/ci.yml`](.github/workflows/ci.yml) | Schema CI, commit lint, hygiene, Swift tests, Android unit tests | CI |

## Contributing

Please read [CONTRIBUTING.md](CONTRIBUTING.md). The short version:

- **Conventional Commits** on every commit (`feat(protocol): …`, `docs(readme): …`).
- This repository is **public**. Never commit secrets, real emails, real Tailscale IPs, hostnames, or tokens. Use generic examples only.
- Treat `protocol/` as the API: if you change the wire format, update schemas **and** golden vectors in the same PR.

## License

[MIT](LICENSE) © Macroid Contributors
