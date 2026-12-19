## Summary

<!-- What changed and why. Reference protocol types / modules by name. -->

## Module

- [ ] `protocol/`
- [ ] `macos/` (`MacroidProtocol` / `MacroidClipboard` / `MacroidTransport` / `MacroidDiscovery` / `MacroidApp`)
- [ ] `android/` (`protocol` / `transport` / `clipboard` / `discovery` / `service` / `ui`)
- [ ] `docs/` or CI

## Protocol

- [ ] No wire-format change, **or** schemas + golden vectors in `tests/protocol/vectors/` were updated
- [ ] `python3 tests/protocol/validate.py` passes locally

## Hygiene

- [ ] Conventional Commits title (`feat(scope): …`)
- [ ] No secrets, tokens, real Tailscale IPs/hostnames, emails, or `.env` files
- [ ] Examples stay generic (`100.64.0.10`, `my-mac.tailnet.ts.net`)
