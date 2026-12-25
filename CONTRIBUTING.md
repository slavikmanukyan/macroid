# Contributing to Macroid

Thank you for helping. This guide covers how to build and test, how to change the protocol, and what to check before opening a pull request.

## Build and test

| Part | Needs | Command |
| --- | --- | --- |
| macOS | macOS 14+, Swift toolchain | `cd macos && swift test` |
| Android | JDK 17, Android SDK 35 | `cd android && ./gradlew testDebugUnitTest` |
| Protocol | Python 3 | `python3 tests/protocol/validate.py` |

The protocol tests need `python3 -m pip install -r tests/protocol/requirements.txt` once. Before pushing, also run the two repository checks that CI runs:

```bash
python3 scripts/hygiene_check.py
python3 scripts/commitlint.py
```

### Previewing the Android design

Debug builds include a preview that shows any screen with made-up data, so you can work on the interface without a paired Mac:

```bash
adb shell am start -a android.intent.action.VIEW -d macroid-preview://home
```

Scenes: `home`, `files`, `transfer`, `offline`, `unpaired`, `settings`, `settings-setup`, `pairing`, `terminal`, `screen`, `control`, `screen-waiting`.

## Keep private data out

This repository is **public**. Assume everything in it is copied and indexed.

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

CI runs `scripts/hygiene_check.py` and fails the pull request if env files, private-key blocks, non-example `100.x.y.z` addresses, non-example `*.ts.net` names, real emails, or common secret prefixes show up.

## Commit messages

Every commit must follow [Conventional Commits](https://www.conventionalcommits.org/):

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

Use one of these scopes:

`protocol`, `macos`, `macos/protocol`, `macos/clipboard`, `macos/transport`, `macos/discovery`, `macos/app`, `android`, `android/protocol`, `android/transport`, `android/clipboard`, `android/discovery`, `android/service`, `android/ui`, `docs`, `ci`

CI lints PR commits with `scripts/commitlint.py`.

## Project layout

Prefer pull requests that change one module and its tests. Changes to the wire format start in `protocol/`.

| Module | Path | Responsible for |
| --- | --- | --- |
| Protocol spec | `protocol/` | Envelope, schemas, constants, PROTOCOL.md |
| Protocol tests | `tests/protocol/` | Golden vectors, `validate.py` |
| MacroidProtocol | `macos/Sources/MacroidProtocol` | Codable models, digest, JSON coding |
| MacroidClipboard | `macos/Sources/MacroidClipboard` | NSPasteboard watcher/writer, `LoopGuard` |
| MacroidTransport | `macos/Sources/MacroidTransport` | Tailscale-bound HTTP/WS server, pairing, auth |
| MacroidDiscovery | `macos/Sources/MacroidDiscovery` | `tailscale status --json` / LocalAPI |
| MacroidActions | `macos/Sources/MacroidActions` | Allowlisted quick actions |
| MacroidScreen | `macos/Sources/MacroidScreen` | Screen capture |
| MacroidControl | `macos/Sources/MacroidControl` | Pointer and keyboard injection |
| MacroidTerminal | `macos/Sources/MacroidTerminal` | Phone terminal shell |
| MacroidApp | `macos/Sources/MacroidApp` | Menu bar UI, settings, pairing |
| Android protocol | `android/.../protocol` | Kotlinx Serialization models |
| Android transport | `android/.../transport` | OkHttp WS + HTTP pairing client |
| Android clipboard | `android/.../clipboard` | ClipboardManager + loop guard |
| Android discovery | `android/.../discovery` | Tailscale peers, QR, manual host |
| Android files | `android/.../filedrop` | Transfers, history, phone file library |
| Android screen | `android/.../screen` | Frame decoding, pointer, scroll and typing |
| Android notifications | `android/.../notifications` | Notification listener and mirroring |
| Android service | `android/.../service` | Foreground service, Quick Settings tile |
| Android UI | `android/.../ui` | Compose navigation and screens |

Modules talk to each other through their public interfaces, not their internals.

## Protocol changes

1. Edit `protocol/PROTOCOL.md` and `protocol/constants.json`.
2. Update JSON Schema under `protocol/schemas/`.
3. Add valid **and** invalid vectors under `tests/protocol/vectors/`.
4. Run `python3 tests/protocol/validate.py` (install `tests/protocol/requirements.txt`).
5. Mirror field names in both `MacroidProtocol` (Swift) and `dev.macroid.protocol` (Kotlin). They can follow in a separate pull request.

Unknown `type` values must remain ignorable. Bump `version` only for breaking envelope changes.

## Pull request checklist

- [ ] The title follows Conventional Commits
- [ ] The change covers one module, or the protocol and both platforms
- [ ] Tests pass for the parts you changed
- [ ] `python3 tests/protocol/validate.py` if `protocol/` or vectors changed
- [ ] No secrets / real tailnet identifiers
- [ ] Docs updated when behavior changes (`docs/` or `PROTOCOL.md`)

## Issues and pull requests

Use the [issue chooser](https://github.com/slavikmanukyan/macroid/issues/new/choose) for bugs, pairing problems, feature requests, design feedback and documentation. Follow [SECURITY.md](SECURITY.md) for vulnerabilities.

Open a pull request against `main`. CI checks the PR title as well as commit messages. We squash merge using the PR title. Resolve review conversations and update your branch before merging. For documentation-only changes, the platform jobs are skipped.

To reproduce the platform checks, run `scripts/package-mac.sh` on a Mac and `cd android && ./gradlew testDebugUnitTest lintDebug assembleRelease` with JDK 17. Maintainers can follow the [release guide](docs/RELEASING.md).
