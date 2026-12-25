# Security model

Macroid moves sensitive data between a phone and a Mac, and can let the phone control the Mac. This document describes what it trusts, what it does not, and how each feature is protected. To report a problem, see the [security policy](../SECURITY.md).

**At a glance**

| | Default | Turned on by | Also requires |
| --- | --- | --- | --- |
| Clipboard sync | On after pairing | Pairing | |
| File transfer | On after pairing | Pairing | Accepting each file |
| Phone files | On after pairing | Pairing | Android storage permission |
| Shizuku auto-sync | Off | Phone settings | Shizuku permission |
| Notification mirroring | Off | Phone settings | Notification Access |
| Quick actions | Off | Mac settings, per action | |
| Screen view | Off | Mac settings | Screen Recording |
| Screen control | Off | Mac settings, with confirmation | Accessibility, and Control on the phone |
| Terminal | Off | Mac settings, with confirmation | |

## macOS permission guide

When you click **Grant** for Accessibility or Screen Recording, Macroid opens System Settings. Turn on Macroid in the list. If it is missing, drag the app icon from the guide or click **+** and select Macroid in Applications. You may need to quit and reopen Macroid. For notifications, use **Open Settings** in the Notifications tab after pairing and enabling mirroring.

The guide uses the System Settings window’s position and size to place its panel. It does not capture screen pixels, click controls or change permissions. A drag supplies the local app’s file URL. Only macOS can confirm access. Closing the panel leaves your permissions unchanged.

## What we trust

| Layer | Assumption |
| --- | --- |
| Tailscale WireGuard | Nodes on the tailnet are the user’s devices (or devices the user admitted). Traffic is encrypted and authenticated on the wire. |
| Tailscale CGNAT / MagicDNS | `100.64.0.0/10` and `*.ts.net` are not reachable from the public Internet or from the unmanaged LAN. |
| Device OS | The user unlocks the phone and the Mac. We do not attempt to hide clipboard contents from the OS owner. |
| Pairing human | Someone who can see the Mac screen can read the 6-digit code. That person is allowed to pair a phone. |

Macroid does **not** currently add a second E2E encryption layer on top of Tailscale. If an attacker is already on your tailnet as an accepted node, consider them in the trusted computing base until we add optional HMAC-required mode or per-payload keys.

## What we do not trust

- The public Internet, coffee-shop Wi-Fi, and the LAN
- A Macroid-operated cloud (there isn’t one)
- Clipboard *content* in logs, crash reports, or issue trackers
- Pairing codes after TTL (300 seconds) or after `pairingMaxAttempts` failures
- Source IPs outside `100.64.0.0/10` (except loopback in development)

## Network binding

The host MUST bind port **17490** to the Tailscale interface (or loopback in dev). Production builds MUST NOT listen on `0.0.0.0`, a LAN NIC, or a public address. Incoming TCP from a non-CGNAT source MUST receive **403** `not_on_tailnet`.

Pairing QR `host` values that are not MagicDNS (`*.ts.net`) or CGNAT literals are schema-invalid. Example legal values: `my-mac.tailnet.ts.net`, `100.64.0.10`.

HTTP inside the tailnet is cleartext **on purpose** in v1: WireGuard already encrypts. Android denies app-wide cleartext (`usesCleartextTraffic=false`) and permits it only through `network_security_config.xml` for `*.ts.net` (`includeSubdomains="true"`). Android Network Security Config cannot express CIDR ranges, so cleartext `ws://` on Android **requires MagicDNS** (`*.ts.net`, enabled by default in Tailscale). `wss://` issued with `tailscale cert` also works on `*.ts.net`. CGNAT (`100.64.0.0/10`, octets `0–255`) and Tailscale IPv6 ULA literals remain protocol-valid and are checked at runtime; they are not granted Android cleartext. Pairing `wsUrl` MUST target `100.64.0.0/10`, `fd7a:115c:a1e0::/48`, or `*.ts.net`. WebSocket upgrades MUST use `Authorization: Bearer` only — never `?access_token=`. Do not port-forward 17490 through a home router.

## Pairing and authentication

1. Host displays a cryptographically random 6-digit code (leading zeros allowed) with a 300s TTL.
2. Client `POST /v1/pair` from a CGNAT source.
3. Host returns a high-entropy `deviceToken` prefixed `macroid_` (≥128 bits of randomness).
4. Subsequent HTTP and the WebSocket upgrade use `Authorization: Bearer <deviceToken>` only. Query-string tokens are forbidden.
5. `DELETE /v1/pair` revokes that token.

The pairing failure limit is **global**: 5 failed attempts per 300s on the host, not per code. **Any** failed attempt invalidates the current pairing code; the user must generate a new one. Successful pairing also consumes the code.

Store tokens in:

- macOS: Keychain (this device, not iCloud unless the user opts in later)
- Android: Encrypted SharedPreferences / Keystore

Never log `deviceToken`, `pairingCode`, clipboard `text`, notification bodies, or file chunk `data`. Log `type`, envelope `id`, `sha256`, `byteLength`, notification `key`, `packageName`, and `transferId` only.

Optional v1 HMAC (`X-Macroid-Signature`) is specified in PROTOCOL.md §7.5 so we can require it later without a new envelope version.

## Quick actions

Remote actions are a fixed catalog (`lock_mac`, `pause_media`, `open_url`, `toggle_mute`). Quick actions never carry an arbitrary command string. The Mac default-denies every action until the user grants it in Settings. `open_url` accepts only `http://` and `https://` URLs; `file:`, `javascript:`, `ssh:`, and custom schemes are rejected before the OS opener runs.

## Clipboard privacy

Clipboard data is **sensitive by default**. Controls:

| Control | Behavior |
| --- | --- |
| Password-manager exclusions | macOS can often attribute `originApp` via the frontmost app. **Android cannot reliably verify `originApp`**: clipboard reads do not expose a trustworthy source package to third-party apps. Treat Android `originApp` as optional and untrusted. Prefer the `sensitive` flag and user-initiated push. |
| `sensitive` flag | Sender MAY mark an update. Receivers SHOULD skip the system clipboard unless the user enabled **Include sensitive clips**. |
| Size cap | 1 MiB UTF-8 text/HTML/RTF. Images are capped at 8 MiB and 4096 px, then downscaled. Larger payloads are not sent. |
| Empty clipboard | Allowed, but implementations MAY debounce clears (300ms) to avoid wipe storms. |
| No cloud history | Macroid does not persist clipboard bodies. Loop prevention keeps only `lastRemoteAppliedHash` in memory. |
| Android 10+ read restriction | Background services cannot read the clipboard. Default Android → Mac paths require a focused activity, share sheet, or app focus. |
| Optional Shizuku auto-sync | Off by default. When the user opts in and grants Shizuku, a shell-UID UserService can read background clips. Sensitive clips are still skipped unless **Include sensitive clips** is on. Shizuku itself is a privileged helper the user installs and starts; Macroid does not bundle it. |

## Notification privacy

Notification mirroring is **off by default**. The Android listener stays disabled until the user opts in and grants Notification Access. Message bodies are redacted unless the user enables **Show full text**. Macroid never forwards its own notifications, ongoing / foreground-service noise, lock-screen-secret alerts, local-only notifications, or group summaries. Logs may include notification `key` and `packageName`, never `title`, `text`, or `replyText`.

v1 does not inspect *content* for password-shaped strings (too many false positives). Origin-app exclusion is best-effort on macOS and unreliable on Android.

## Screen view

- Available only to the paired device. Other tailnet members cannot start a capture.
- Off until the Mac user turns on **Allow screen view**. macOS Screen Recording permission is also required. Without it no frames are sent.
- Capture starts on request and stops when the phone leaves the view or goes to the background, on disconnect or unpair, or with **Stop viewing** on the Mac.
- After a dropped connection the phone may resume a view that is still open, but never one the Mac user ended.
- The phone blocks screenshots and screen recording of the view (`FLAG_SECURE`).
- Frames use the existing connection, with no second port, and are never logged.

## Screen control

- Off until the Mac user turns on **Allow screen control** and confirms. macOS Accessibility permission is also required. Without it nothing is injected.
- Works only while the screen stream is running, so the Mac always shows that a phone is connected to it.
- The phone starts view-only. Its user must tap **Control the Mac** each time.
- **Stop** on the phone or **Stop control** on the Mac ends control and leaves the view running. Control also ends on disconnect, unpair or when the setting is turned off.
- Keys and typed text are never logged.

## Phone terminal

> [!WARNING]
> A terminal command can do anything your Mac user account can. It also inherits every macOS permission Macroid holds, including Screen Recording and Accessibility, **even when screen view and screen control are off**.

- Off until the Mac user turns on **Allow phone terminal** and confirms. Only the paired device can use it.
- One command runs at a time, in its own process group. Stop, disconnect and unpair end the whole group.
- Leaving the terminal screen on the phone does not stop a command.
- The Mac menu bar shows the running command and offers **Stop**.
- The working directory resets to the home folder on disconnect, unpair or when the terminal is turned off.
- Commands, output and history are never logged. History stays in memory for the app session.
- The phone blocks screenshots and screen recording of the terminal.

## File transfer

- Nothing is written until the receiver confirms the file name, size and sender. The one exception is a download the Mac user just requested from **Phone Files**.
- File names are reduced to a single safe name. Path traversal, leading dots, control characters, reserved names and names over 255 bytes are refused.
- Temporary files are named after a validated transfer ID and must stay inside the transfer folder. Symbolic links are refused.
- The whole file is verified with SHA-256. A mismatch deletes it.
- File contents are never logged.

## Phone files

- The Mac sees only `Downloads`, `Documents`, `Pictures` and `Movies`, and only what Android's storage permission allows.
- Absolute paths, `..` and backslashes are refused, and the four folders themselves cannot be renamed or deleted.
- The Mac asks for confirmation before every delete.

## Threat scenarios

| Threat | Mitigation |
| --- | --- |
| Attacker on the LAN sniffs HTTP | Bind Tailscale-only; LAN sources 403 |
| Random Internet host hits :17490 | Port is not on a public interface |
| Tailnet member who is not the paired phone | No valid `deviceToken`; 401 on `/v1/ws` and `/v1/pair` without the code |
| Shoulder-surfs the pairing code | 300s TTL; any failure invalidates the code; global 5-attempt window |
| Infinite clipboard loop DoS | SHA-256 `LoopGuard` on both sides |
| Token leaked in a screenshot / log | `macroid_` prefix for secret scanning; rotate via unpair + pair |
| Public repo leak of a real node IP | Hygiene CI; CONTRIBUTING examples-only rule |

## Logging and crash reports

Macroid has no telemetry. Any future addition must:

- Be opt-in
- Hash clipboard contents and never send the text
- Remove tokens and pairing codes
- Leave out Tailscale node and auth keys
