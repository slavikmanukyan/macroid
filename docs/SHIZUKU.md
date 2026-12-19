# Optional Shizuku background clipboard sync

Macroid’s default Android → Mac path is an explicit push: Quick Settings tile, notification action, Share sheet, or app focus. That path needs no extra apps.

Android 10+ blocks background clipboard reads. If you want copies on the phone to appear on the Mac without tapping Push, you can opt in to Shizuku.

## Setup

1. Install [Shizuku](https://shizuku.rikka.app/download/).
2. Start Shizuku:
   - **Android 11+ without a computer:** enable Developer options → Wireless debugging, then follow Shizuku’s on-device start flow.
   - **Root / Sui:** start Shizuku or Sui as usual.
3. Open Macroid → Settings → enable **Automatic Background Sync (Shizuku)**. The switch is off by default.
4. Grant Macroid permission in the Shizuku prompt.

Status in Settings shows **Not installed**, **Shizuku not running**, **Permission required**, or **Active**.

## After reboot

On non-rooted phones, Shizuku stops when the device restarts. Start Shizuku again (Wireless Debugging), then reopen Macroid. Root / Sui setups usually come back without that extra step.

## What stays the same

- Tile, notification, Share sheet, and in-app Push still work if Shizuku is off or unavailable.
- Sensitive clips (password managers, OTPs) are not auto-pushed unless **Sync sensitive clips** is on.
- Clipboard text still uses the existing `clipboard.update` protocol, UTF-8 digest, SHA-256 loop guard, and 1 MiB size cap.
- Traffic stays on the Tailscale tailnet. Shizuku only grants local clipboard access on the phone.
