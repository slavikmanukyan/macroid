# Contributing to Macroid

Thanks for helping build an Android ↔ macOS companion that stays on the tailnet.

## Public repository hygiene (strict)

`slavikmanukyan/macroid` is **public**. Assume every byte is crawled.

**Never commit:**

- Real names, emails, phone numbers, or employer identifiers
- Real Tailscale IPs, MagicDNS names, or node IDs
- Auth keys, device tokens, pairing codes from a live session, Keychain dumps
- `.env` files, `local.properties`, keystores, PEM/P12 private keys

**Always use generic examples:**

| Kind | Use this | Not this |
| --- | --- | --- |
| CGNAT | `100.64.0.10` | your actual `100.x.x.x` |
| MagicDNS | `my-mac.tailnet.ts.net` | your real `*.ts.net` name |
| Token | `macroid_` + obviously fake payload | a token that ever authenticated |

CI runs `scripts/hygiene_check.py` and will fail the PR if env files, private-key blocks, non-example `100.x.y.z` addresses, non-example `*.ts.net` names, real emails, or common secret prefixes show up.

## Conventional Commits

**Every commit message** must match [Conventional Commits](https://www.conventionalcommits.org/):

```
type(scope): short description
```

Allowed types: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`.

Examples:

```
feat(protocol): define v1 clipboard sync schema
docs(readme): add architecture overview and setup guide
ci: add protocol validation and commit lint workflow
feat(macos/clipboard): watch NSPasteboard with SHA-256 loop guard
fix(android/transport): reconnect WebSocket after heartbeat timeout
```

Scopes (use these so parallel work stays searchable):

`protocol`, `macos`, `macos/protocol`, `macos/clipboard`, `macos/transport`, `macos/discovery`, `macos/app`, `android`, `android/protocol`, `android/transport`, `android/clipboard`, `android/discovery`, `android/service`, `android/ui`, `docs`, `ci`

CI lints PR commits with `scripts/commitlint.py`.

## Module ownership

Each directory is an independent seam. Prefer PRs that touch **one** module plus tests. Cross-cutting wire changes belong in `protocol/` first.

| Module | Path | Owns |
| --- | --- | --- |
| Protocol spec | `protocol/` | Envelope, schemas, constants, PROTOCOL.md |
| Protocol tests | `tests/protocol/` | Golden vectors, `validate.py` |
| MacroidProtocol | `macos/Sources/MacroidProtocol` | Codable models, digest, JSON coding |
| MacroidClipboard | `macos/Sources/MacroidClipboard` | NSPasteboard watcher/writer, `LoopGuard` |
| MacroidTransport | `macos/Sources/MacroidTransport` | Tailscale-bound HTTP/WS server, pairing, auth |
| MacroidDiscovery | `macos/Sources/MacroidDiscovery` | `tailscale status --json` / LocalAPI |
| MacroidApp | `macos/Sources/MacroidApp` | Menu bar UI, pairing sheet, status |
| Android protocol | `android/.../protocol` | Kotlinx Serialization models |
| Android transport | `android/.../transport` | OkHttp WS + HTTP pairing client |
| Android clipboard | `android/.../clipboard` | ClipboardManager + loop guard |
| Android discovery | `android/.../discovery` | Tailscale peers, QR, manual host |
| Android service | `android/.../service` | Foreground service, Quick Settings tile |
| Android UI | `android/.../ui` | Compose navigation and screens |

Do not reach into another module’s internals. Talk across boundaries through the protocols/interfaces already stubbed.

### Single-owner shared files

These files are merge-conflict hotspots. **One owner per PR**; other agents request a change instead of editing in parallel.

| File | Owner | Notes |
| --- | --- | --- |
| `protocol/PROTOCOL.md`, `protocol/schemas/*`, `protocol/constants.json` | protocol | Wire changes land here first |
| `macos/Package.swift` | macos/app (architect for target graph) | Adding a target is a coordinated change |
| `android/app/src/main/AndroidManifest.xml` | android/app | Activities, services, NSC |
| `android/app/build.gradle.kts` | android/app | Dependencies and SDK levels |
| `android/gradle/libs.versions.toml` | android/app | Version catalog |
| `android/app/src/main/res/values/strings.xml` | android/ui | User-visible strings |
| `android/app/src/main/res/xml/network_security_config.xml` | android/transport | Cleartext policy |
| `.github/workflows/ci.yml` | ci | |

Android UI screens live one-per-file under `android/.../ui/screens/` (`StatusScreen.kt`, `PairingScreen.kt`, `SettingsScreen.kt`).

## Protocol changes

1. Edit `protocol/PROTOCOL.md` and `protocol/constants.json`.
2. Update JSON Schema under `protocol/schemas/`.
3. Add valid **and** invalid vectors under `tests/protocol/vectors/`.
4. Run `python3 tests/protocol/validate.py` (install `tests/protocol/requirements.txt`).
5. Mirror field names in both `MacroidProtocol` (Swift) and `dev.macroid.protocol` (Kotlin) in follow-up PRs if this one is spec-only.

Unknown `type` values must remain ignorable. Bump `version` only for breaking envelope changes.

## Pull request checklist

- [ ] Conventional Commit title
- [ ] Module-scoped diff (or protocol + both platform models)
- [ ] `python3 tests/protocol/validate.py` if `protocol/` or vectors changed
- [ ] No secrets / real tailnet identifiers
- [ ] Docs updated when behavior changes (`docs/` or `PROTOCOL.md`)

Use `.github/PULL_REQUEST_TEMPLATE.md`.

## Local checks

```bash
python3 -m pip install -r tests/protocol/requirements.txt
python3 tests/protocol/validate.py
python3 scripts/hygiene_check.py
python3 scripts/commitlint.py
```

macOS: `cd macos && swift test` (macOS 14+ toolchain).

Android: `cd android && ./gradlew testDebugUnitTest` (JDK 17, API 34–35, minSdk 29).
