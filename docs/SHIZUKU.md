# Automatic sync with Shizuku

By default, sending the phone's clipboard to the Mac takes one tap: the app, the notification, the Quick Settings tile or the share sheet. Android 10 and later block apps from reading the clipboard in the background, so Macroid cannot do it silently on its own.

[Shizuku](https://shizuku.rikka.app/) is a separate app that can grant that access. With it, anything you copy on the phone appears on the Mac by itself. It is optional and off by default.

## Set it up

1. Install [Shizuku](https://shizuku.rikka.app/download/).
2. Start Shizuku.
   - **Android 11 or later, no computer:** turn on Developer options → Wireless debugging, then follow the steps in Shizuku.
   - **Rooted, or using Sui:** start it as usual.
3. In Macroid, open **Settings** and turn on **Automatic sync with Shizuku**.
4. Allow Macroid when Shizuku asks.

Macroid's Settings show the current state: **Not installed**, **Shizuku not running**, **Permission required** or **Active**.

> [!IMPORTANT]
> On phones without root, Shizuku stops when the phone restarts. Start it again, then reopen Macroid.

## Good to know

- One-tap push keeps working when Shizuku is off or unavailable.
- Passwords, one-time codes and other clips marked as sensitive are not sent unless **Include sensitive clips** is on.
- The same 1 MiB text limit and loop prevention apply.
- Shizuku only provides clipboard access on the phone. Everything still travels over your tailnet.
