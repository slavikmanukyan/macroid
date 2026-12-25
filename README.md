<div align="center">

<img src="docs/images/logo.svg" width="88" alt="">

# Macroid

**Your Android phone and your Mac, working together over your own private network.**

Shared clipboard, files, notifications, screen control and a terminal.<br>
No cloud, no account, nothing leaves your tailnet.

[![CI](https://github.com/slavikmanukyan/macroid/actions/workflows/ci.yml/badge.svg)](https://github.com/slavikmanukyan/macroid/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-171717.svg)](LICENSE)
[![macOS 14+](https://img.shields.io/badge/macOS-14%2B-171717.svg)](macos/)
[![Android 10+](https://img.shields.io/badge/Android-10%2B-171717.svg)](android/)
[![Protocol v1](https://img.shields.io/badge/protocol-v1-171717.svg)](protocol/PROTOCOL.md)

[Features](#features) · [Get started](#get-started) · [Security](#security) · [How it works](#how-it-works) · [Documentation](#documentation)

<img src="docs/images/hero.png" alt="Macroid in the Mac menu bar, on the Android home screen, and controlling the Mac from the phone">

</div>

## Why Macroid

Continuity is excellent if everything you own comes from one company. Macroid is for people who use **Android and a Mac**, and who already trust [Tailscale](https://tailscale.com/) as their private network. Pair once with a QR code and the two devices talk directly to each other, at home or away.

## Features

| | |
| --- | --- |
| **Clipboard** | Copy on the Mac, paste on the phone. Text, links, images, HTML and rich text. From the phone, push with one tap or [sync automatically with Shizuku](docs/SHIZUKU.md). |
| **Files** | Send files either way from the app, Finder or the Android share sheet. Transfers are confirmed, resumable and checksummed. |
| **Phone files** | Browse Downloads, Documents, Pictures and Movies from the Mac. Download, upload, rename and delete. |
| **Mac screen** | Watch the Mac from the phone, with pinch to zoom, pan and landscape. |
| **Mac control** | Use the phone as a trackpad and keyboard for the Mac. |
| **Terminal** | Run shell commands on the Mac and stream the output. |
| **Notifications** | See phone notifications on the Mac, with message text hidden until you say otherwise. |
| **Quick actions** | Lock the Mac, pause media, mute, or open a link. |

Everything that lets the phone act on the Mac is **off until you turn it on**.

<div align="center">
<br>
<img src="docs/images/android-home.png" width="23%" alt="Android home screen in dark mode">
<img src="docs/images/android-files.png" width="23%" alt="Incoming and outgoing file transfers">
<img src="docs/images/android-control.png" width="23%" alt="Controlling the Mac with the phone as a trackpad">
<img src="docs/images/android-terminal.png" width="23%" alt="Mac terminal on the phone">
</div>

### Controlling the Mac

Open **Mac screen** on the phone and tap **Control the Mac**. The whole screen becomes a trackpad, and the view follows the pointer.

| Touch | On the Mac |
| --- | --- |
| Slide | Move the pointer |
| Tap, or tap twice | Click, or double-click |
| Hold, or tap with two fingers | Right-click |
| Hold, then slide | Drag or select |
| Slide two fingers | Scroll |
| Pinch | Zoom the view |

**Keyboard** opens the phone's own keyboard, with an extra row for esc, tab, ⌘ ⇧ ⌥ ⌃ and the arrows. **Stop** returns to viewing only.

## Get started

You need a Mac on macOS 14 or later, a phone on Android 10 or later, and both signed in to the **same Tailscale network**. The [Tailscale guide](docs/TAILSCALE_SETUP.md) covers that part.

Check [GitHub Releases](https://github.com/slavikmanukyan/macroid/releases) for published builds and checksums.

### 1. Install the Mac app

Open the downloaded DMG, drag **Macroid** onto **Applications**, then eject the disk image. Open Macroid from Applications and look for it in the menu bar.

The Mac app is ad hoc signed and has not been notarized by Apple. If macOS cannot verify the developer, check the release source and checksum before deciding whether to proceed. See [Apple’s Gatekeeper guidance](https://support.apple.com/en-us/102445). You can also build locally.

<details>
<summary>Build the Mac app from source</summary>

With Xcode 15 or later, or a Swift 5.9 toolchain:

```bash
cd macos
swift build -c release

APP=Macroid.app/Contents
mkdir -p "$APP/MacOS" "$APP/Resources"
cp "$(swift build -c release --show-bin-path)/Macroid" "$APP/MacOS/"
cp Resources/Info.plist "$APP/"
cp Resources/AppIcon.icns "$APP/Resources/"
codesign --force --sign - Macroid.app
open Macroid.app
```

Macroid appears in the menu bar. For a quick look during development, `swift run Macroid` also works, but notification banners need the app bundle.

</details>

### 2. Install the Android app

Install the release APK on your phone. To install a debug build from source instead, use JDK 17 and the Android SDK with the phone connected by USB.

```bash
cd android
./gradlew installDebug
```

### 3. Pair

1. On the Mac, choose **Pair a Phone…** in the Macroid menu.
2. On the phone, tap **Pair with Mac** and scan the QR code.
3. Copy something on the Mac. It is on the phone.

### 4. Turn on what you want

| Feature | Where |
| --- | --- |
| Screen view and control | Mac: Settings → Screen |
| Terminal | Mac: Settings → Terminal |
| Quick actions | Mac: Settings → Quick Actions |
| Notifications | Phone: Settings → **Mirror to Mac** |
| Automatic phone → Mac clipboard | Phone: Settings → **Automatic sync with Shizuku** ([guide](docs/SHIZUKU.md)) |

> [!NOTE]
> Android 10 and later stop apps from reading the clipboard in the background. That is why phone → Mac takes a tap by default: the app, the notification, the Quick Settings tile or the share sheet. Mac → phone is always automatic.

## Security

- **Direct connection.** Traffic goes from phone to Mac over Tailscale's WireGuard encryption. There is no Macroid server.
- **Not on your LAN or the internet.** The Mac listens only on its Tailscale address and refuses everything else.
- **Paired devices only.** A 6-digit code that expires in 5 minutes is exchanged for a device token, kept in the Mac's Keychain and Android's Keystore.
- **Off by default.** Screen view, screen control, terminal, quick actions and notification mirroring each need your consent.
- **Always visible, always stoppable.** The Mac menu shows when the phone is watching, controlling or running a command, with a Stop button.
- **Private by habit.** Clipboard contents, keystrokes, commands and notification text are never logged.

> [!IMPORTANT]
> Macroid relies on Tailscale for encryption, and a paired phone with the terminal enabled can do anything your Mac user can. Read the [security model](docs/SECURITY.md) before turning it on.

## How it works

The Mac hosts a small HTTP and WebSocket server. The phone connects to it. Everything travels as versioned JSON messages over that one connection.

```mermaid
flowchart LR
  subgraph phone [Android]
    A1[Clipboard and files]
    A2[Notifications]
    A3[Screen, control, terminal]
  end
  subgraph net [Tailscale]
    T{{WireGuard}}
  end
  subgraph mac [macOS menu bar app]
    M1[Pasteboard and Downloads]
    M2[Notification banners]
    M3[Screen capture, input, shell]
  end
  A1 <--> T
  A2 --> T
  A3 <--> T
  T <--> M1
  T --> M2
  T <--> M3
```

Each clipboard change is identified by its SHA-256 hash, so a synced copy never bounces back. New features are negotiated as capabilities, so an older app on one side keeps working.

| Path | Contents |
| --- | --- |
| [`macos/`](macos/) | Menu bar app. Swift Package, SwiftUI. |
| [`android/`](android/) | Phone app. Kotlin, Jetpack Compose. |
| [`protocol/`](protocol/) | Specification, JSON Schemas and shared constants. |
| [`tests/protocol/`](tests/protocol/) | Golden test vectors that both apps must pass. |
| [`docs/`](docs/) | Guides and design notes. |

## Documentation

| Guide | What it covers |
| --- | --- |
| [Tailscale setup](docs/TAILSCALE_SETUP.md) | Connecting both devices, access rules and troubleshooting |
| [Automatic sync with Shizuku](docs/SHIZUKU.md) | Hands-free phone → Mac clipboard |
| [Architecture](docs/ARCHITECTURE.md) | How the apps are built and how each feature works |
| [Security model](docs/SECURITY.md) | What is trusted, what is not, and every control |
| [Security audit](docs/security-audit.md) | Findings from the December 2026 review |
| [Protocol](protocol/PROTOCOL.md) | The complete wire format |
| [Roadmap](docs/ROADMAP.md) | What has shipped and what may come next |

## Contributing

Issues and pull requests are welcome. Start with [CONTRIBUTING.md](CONTRIBUTING.md). This repository is public, so please use example hostnames and addresses, never your own.

Found a vulnerability? See [SECURITY.md](SECURITY.md).

## License

[MIT](LICENSE) © Macroid Contributors. The Android app includes the Geist typefaces under the [SIL Open Font License](docs/licenses/Geist-OFL.txt).
