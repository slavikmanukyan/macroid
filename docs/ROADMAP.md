# Roadmap

Macroid grows by adding message types and capabilities to protocol v1. Existing apps keep working when a new feature lands.

## Shipped

| Release | Feature | Highlights |
| --- | --- | --- |
| 1.0 | **Clipboard text** | Pairing by QR or 6-digit code, two-way sync, loop prevention, optional [Shizuku auto-sync](SHIZUKU.md) |
| 1.1 | **Rich clipboard** | PNG and JPEG images, HTML and RTF, size limits, progress and cancel |
| 1.2 | **File transfer** | Finder and share sheet, confirmation, resume, SHA-256 checks, saves to Downloads |
| 1.3 | **Notifications** | Android → Mac banners, dismiss and reply actions, message text hidden by default |
| 1.4 | **Quick actions** | Lock, pause media, mute, open a link, each allowed separately on the Mac |
| 1.5 | **Mac screen** | Live view with zoom, pan and reconnect, plus trackpad and keyboard control |
| 1.6 | **Terminal** | Shell commands with streamed output, a working directory and Stop |
| Latest | **Phone files** | Browse, download, upload, rename and delete phone files from the Mac |

## Under consideration

| Idea | Notes |
| --- | --- |
| Several phones per Mac | One Mac, more than one paired phone. No routing between phones. |
| Shared clipboard history | Local only, opt-in, encrypted at rest. |
| Required message signing | HMAC is specified and optional today. It can become mandatory without a new message format. |
| Automatic discovery on Android | Find the Mac through Tailscale instead of a QR code. |
| iOS app | The protocol identifies platforms, but only Android and macOS exist today. |

## Not planned

- **Cloud relay or Tailscale Funnel.** Either would expose Macroid outside your private network.
- **Mac → Android notifications.** macOS does not offer a supported way to read them.

## Compatibility rules

- New message types keep `version: 1`, and apps ignore types they do not know.
- A breaking change to the message envelope needs `version: 2` and its own schema directory.
- Every new type ships with a JSON Schema and golden test vectors in the same pull request.
