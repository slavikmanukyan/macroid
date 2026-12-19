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

HTTP inside the tailnet is cleartext **on purpose** in v1: WireGuard already encrypts. Android `usesCleartextTraffic` is enabled for that reason. Do not port-forward 17490 through a home router.

## Pairing and authentication

1. Host displays a cryptographically random 6-digit code (leading zeros allowed) with a 300s TTL.
2. Client `POST /v1/pair` from a CGNAT source.
3. Host returns a high-entropy `deviceToken` prefixed `macroid_` (≥128 bits of randomness).
4. Subsequent HTTP and the WebSocket upgrade use `Authorization: Bearer <deviceToken>`.
5. `DELETE /v1/pair` revokes that token.

Failed pairing attempts are rate-limited (5 per 300s per code). Codes are single-use once redeemed.

Store tokens in:

- macOS: Keychain (this device, not iCloud unless the user opts in later)
- Android: Encrypted SharedPreferences / Keystore

Never log `deviceToken`, `pairingCode`, or clipboard `text`. Log `type`, envelope `id`, `sha256`, and `byteLength` only.

Optional v1 HMAC (`X-Macroid-Signature`) is specified in PROTOCOL.md §7.5 so we can require it later without a new envelope version.

## Clipboard privacy

Clipboard data is **sensitive by default**. Controls:

| Control | Behavior |
| --- | --- |
| Password-manager exclusions | Watchers skip outbound sync when `originApp` / package is in a denylist (1Password, Bitwarden, LastPass, KeePassXC, …). Users can extend the set. |
| `sensitive` flag | Sender MAY mark an update. Receivers SHOULD skip the system clipboard unless the user enabled “sync sensitive content”. |
| Size cap | 1 MiB UTF-8. Larger payloads are not sent. |
| Empty clipboard | Allowed, but implementations MAY debounce clears (300ms) to avoid wipe storms. |
| No cloud history | Macroid does not persist clipboard bodies. `lastAppliedHashes` is in-memory only (ring of 16). |

v1 does not inspect *content* for password-shaped strings (too many false positives). Origin-app exclusion is the primary filter.

## Threat scenarios

| Threat | Mitigation |
| --- | --- |
| Attacker on the LAN sniffs HTTP | Bind Tailscale-only; LAN sources 403 |
| Random Internet host hits :17490 | Port is not on a public interface |
| Tailnet member who is not the paired phone | No valid `deviceToken`; 401 on `/v1/ws` and `/v1/pair` without the code |
| Shoulder-surfs the pairing code | 300s TTL, 5 attempts, single use |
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
