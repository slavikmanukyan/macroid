# Security

Macroid moves clipboard contents — which often include secrets — between a phone and a Mac. This document is the threat model, the network assumptions, and the controls we actually implement.

Report vulnerabilities privately if you can; do not open public issues that include live tokens, real tailnet identifiers, or clipboard dumps.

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
| `sensitive` flag | Sender MAY mark an update. Receivers SHOULD skip the system clipboard unless the user enabled “sync sensitive content”. |
| Size cap | 1 MiB UTF-8 text/HTML/RTF. Images are capped at 8 MiB and 4096 px, then downscaled. Larger payloads are not sent. |
| Empty clipboard | Allowed, but implementations MAY debounce clears (300ms) to avoid wipe storms. |
| No cloud history | Macroid does not persist clipboard bodies. Loop prevention keeps only `lastRemoteAppliedHash` in memory. |
| Android 10+ read restriction | Background services cannot read the clipboard. Default Android → Mac paths require a focused activity, share sheet, or app focus. |
| Optional Shizuku auto-sync | Off by default. When the user opts in and grants Shizuku, a shell-UID UserService can read background clips. Sensitive clips are still skipped unless “sync sensitive content” is on. Shizuku itself is a privileged helper the user installs and starts; Macroid does not bundle it. |

## Notification privacy

Notification mirroring is **off by default**. The Android listener stays disabled until the user opts in and grants Notification Access. Message bodies are redacted unless the user enables **Full notification text**. Macroid never forwards its own notifications, ongoing / foreground-service noise, lock-screen-secret alerts, local-only notifications, or group summaries. Logs may include notification `key` and `packageName`, never `title`, `text`, or `replyText`.

v1 does not inspect *content* for password-shaped strings (too many false positives). Origin-app exclusion is best-effort on macOS and unreliable on Android.

## Screen view

The Mac screen stream is available only on the paired, Bearer-authenticated WebSocket. Unpaired tailnet peers cannot start capture. **Allow screen view** is off by default; a paired phone cannot start capture until the Mac user opts in. Frames travel as JPEG on the existing Tailscale connection; Macroid does not open a second port. Capture starts only after the phone sends `screen.start` and stops on `screen.stop`, disconnect, unpair, or a Stop viewing action on the Mac. If the phone is still on the screen route when the Tailscale socket reconnects, and the Mac user has not stopped viewing or turned screen view off, it may send `screen.start` again on the same paired session. It must not resume capture after the app is backgrounded, the route is closed, or the Mac user ends the stream. macOS Screen Recording permission is required after opt-in; without it the host sends no frames and reports `permission_required`. The phone sets `FLAG_SECURE` while the screen view is open. Zoom and pan stay on the phone. Frame bytes are never logged.

## Screen control

Pointer and keyboard control is available only on the paired, Bearer-authenticated WebSocket, and only while the `screen.view` stream is running. **Allow screen control** is off by default and requires a confirmation dialog on the Mac. Opening the phone viewer stays look-only until the phone user turns on Control. A paired phone cannot inject clicks or keys until the Mac user opts in. macOS Accessibility permission is required after opt-in; without it the host injects nothing and reports `permission_required`. Pause on the phone and **Stop control** on the Mac stop injection while the stream can continue as view-only. Control also stops on `screen.stop`, disconnect, unpair, or when the Mac user turns the opt-in off. Typed keys and text are never logged.

## Phone terminal

The phone terminal is available only on the paired, Bearer-authenticated WebSocket. Unpaired tailnet peers cannot start a shell. The Mac default-denies the feature until the user enables **Allow phone terminal** in Settings → Terminal, after a confirmation dialog. Commands run as the Macroid process user in the login shell. The session working directory starts at the home folder, follows `cd` for later commands, and resets to home on disconnect, unpair, or when the terminal is turned off. A phone terminal command therefore inherits every privacy permission Macroid holds, including Screen Recording and Accessibility, even when **Allow screen view** and **Allow screen control** are off. One command runs at a time. The host starts the shell in its own process group and signals that group on `terminal.stop`, disconnect, or unpair. Leaving the phone terminal screen does not stop a running command; disconnect still does. Pipe reads are bounded so a leftover child cannot leave the terminal busy. The Mac menu bar shows the running command locally and offers Stop. Command text, output, and phone command history are never logged. History stays in memory for the app session and is not persisted. The phone sets `FLAG_SECURE` while the terminal screen is open. This runner cannot answer prompts.

## File drop

Incoming files are not written until the user confirms filename, size, and sender. Filenames are sanitized to a single path segment; traversal (`..`), leading dots, control characters, and names longer than 255 UTF-8 bytes are rejected. Temporary files are named from a validated lowercase UUID `transferId` and must resolve inside the transfer temp directory. Transfers are verified with a full-file SHA-256; a mismatch deletes the temporary file. Saves go to Downloads (macOS) or MediaStore Downloads (Android). Chunk bytes are never logged.

## Threat scenarios

| Threat | Mitigation |
| --- | --- |
| Attacker on the LAN sniffs HTTP | Bind Tailscale-only; LAN sources 403 |
| Random Internet host hits :17490 | Port is not on a public interface |
| Tailnet member who is not the paired phone | No valid `deviceToken`; 401 on `/v1/ws` and `/v1/pair` without the code |
| Shoulder-surfs the pairing code | 300s TTL; any failure invalidates the code; global 5-attempt window |
| Compromised GitHub PR adds a webhook exfil | Code review + no network except Tailscale in the app allowlist (future) |
| Infinite clipboard loop DoS | SHA-256 `LoopGuard` on both sides |
| Token leaked in a screenshot / log | `macroid_` prefix for secret scanning; rotate via unpair + pair |
| Public repo leak of a real node IP | Hygiene CI; CONTRIBUTING examples-only rule |

## Logging and crash reports

If you add telemetry later:

- Opt-in only
- Hash clipboard payloads; never send `text`
- Redact Bearer headers and pairing codes
- Do not include Tailscale node keys or auth keys

## Disclosure

This is an MIT-licensed community project. Prefer a private report describing the issue **without** live credentials. Rotate any token you believe was exposed.
