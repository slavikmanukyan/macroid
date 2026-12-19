# Security audit (December 2026)

This note records the hardening pass on `main` for pairing, transport, file drop, quick actions, Android intents, and public-repo hygiene. The standing threat model remains [`docs/SECURITY.md`](SECURITY.md).

## 1. Threat model and scope

Macroid is a Tailscale-only Android ↔ macOS companion. The audit assumed:

- Attackers on the LAN or Internet cannot reach the host port.
- Tailnet members without a pairing code or device token are untrusted.
- A paired peer, or malware on the phone that can fire exported intents, is in scope.
- Clipboard, notification, and file-drop payloads are attacker-controlled once a session exists.

Layers inspected: pairing and token storage, WebSocket handshake, bind policy, frame/JSON/clipboard/file size caps, file-drop path handling, quick-action allowlists, Android manifest/intents/share URIs, sensitive clipboard markers, and log/hygiene rules.

## 2. Findings fixed in this PR

| Severity | Finding | Root cause | Fix | Tests |
| --- | --- | --- | --- | --- |
| Medium | Unbounded concurrent TCP sessions | `MacroidServer.accept` had no cap | 32-connection limiter; excess sockets get **503** `too_many_connections` | `LoopbackHTTPTests.testConcurrentConnectionLimitReturns503` |
| Medium | JSON nesting DoS | Decoders accepted arbitrarily deep objects | Depth cap of 32 before decode on macOS and Android | `JSONLimitsTests`, `JsonLimitsTest`, socket `deeplyNestedJsonCloses4400` |
| Medium | Android HTTP responses unbounded | `response.body.string()` read the whole body | 64 KiB cap on pairing/health/capabilities bodies | `OkHttpPairingClientTest.oversizedHttpResponseIsRejected` |
| Medium | Handshake identity not bound after hello | Later envelopes were not checked against the paired device id | macOS rejects mismatched `sourceDeviceId` with `4401`; Android requires hello first and binds subsequent frames to that id | `LoopbackWebSocketTests.testSpoofedSourceDeviceIdCloses4401`, `OkHttpMacroidSocketClientTest` hello/source cases |
| Medium | File-drop chunk size not enforced | Receivers trusted any Base64 chunk that fit in a frame | Chunks larger than `maxFileDropChunkBytes` or the offer `chunkSize` are rejected | `FileDropEngineTests.testOversizedChunkIsRejected` (Swift + Kotlin) |
| Medium | Staging symlink escape | `.part` / `.json` paths were containment-checked after symlink resolution only | Symlinks in the temp dir or destination are refused; planted links are not followed | `testSymlinkPartFileIsRejected` on both platforms |
| Medium | Stale transfer temps | Disconnect left `.part` files with no expiry | Temps older than 24h, and any symlink temps, are deleted | `testStaleTempFilesAreRemoved` |
| Medium | Share activity accepted `file://` | Exported `ShareClipboardActivity` opened any `EXTRA_STREAM` URI | Only `content://` URIs without `..` or NUL are copied | `SharedUriPolicyTest` |
| Low | Receive buffer growth | `NWConnectionIO` appended without a hard ceiling | HTTP and WS reads cap the reassembly buffer | Covered by existing oversized-frame / header tests |
| Low | Reserved drop names | `CON` / `NUL` / `COM1` passed sanitizers | Reserved device names rejected | Filename sanitizer tests |
| Low | Pairing QR JSON had no depth cap | QR parsers decoded nested objects without the envelope limit | Same 32-level cap as protocol JSON | `PairingQrParserTest.rejectsDeeplyNestedJsonQr` |
| Low | Incomplete `open_url` scheme tests | Runtime already allowed only `http`/`https` | Added `smb:`, `tel:`, `data:`, `about:` rejection cases | `ActionURLTests`, `ActionUrlTest` |
| Low | Token compare coverage | Pairing codes already used constant-time compare | Added explicit token constant-time tests | `PairingManagerTests.testConstantTimeTokenCompare` |

Controls that were already in place and re-verified: CSPRNG 6-digit codes, 300s TTL, single-use invalidation, global 5/300s lockout, `macroid_` tokens with ≥128 bits, Keychain `AfterFirstUnlockThisDeviceOnly`, Android Keystore AES-GCM token wrap, Bearer-only WS upgrade, Tailscale bind (no `0.0.0.0`), source CGNAT checks, default-deny quick actions, `http`/`https` `open_url` gate, `FLAG_IMMUTABLE` explicit PendingIntents, notification redaction default, and `scripts/hygiene_check.py`.

## 3. Residual risks and intentional trade-offs

- **Tailscale is the trust boundary.** v1 does not add a second E2E layer. A compromised accepted tailnet node is inside the TCB until optional HMAC-required mode lands.
- **Cleartext MagicDNS vs TLS.** WireGuard encrypts the path. Android Network Security Config cannot grant cleartext to `100.64.0.0/10`, so `ws://` requires `*.ts.net`. `wss://` with `tailscale cert` remains available. There is no certificate pinning beyond Tailscale identity.
- **OkHttp delivers a fully assembled WebSocket message** before the Android 2.5 MiB check. A hostile *paired* Mac can still force a large allocation. The Mac host enforces frame size while reading.
- **Keychain `AfterFirstUnlockThisDeviceOnly`** keeps tokens usable for background sync after the first unlock. `WhenUnlocked` would hide tokens while the Mac is locked and break that path.
- **Health is unauthenticated** and returns the host `deviceId`. The port is Tailscale-only.
- **File-drop resume** keeps a `.part` file across a short disconnect so a transfer can continue. Stale files expire after 24 hours.
- **Deep link `macroid://pair`** fills the pairing form; the user still confirms. A browsable link can phish a careful user who accepts an attacker-controlled host.
- **Optional HMAC** (`X-Macroid-Signature`) is specified but not required in v1.

Report new issues privately per [`SECURITY.md`](../SECURITY.md). Do not attach live tokens, pairing codes, or clipboard dumps.
