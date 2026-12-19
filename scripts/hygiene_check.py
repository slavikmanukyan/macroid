#!/usr/bin/env python3
"""Refuse secrets, env files, and private keys in a public repository."""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

FORBIDDEN_NAMES = {
    ".env",
    ".env.local",
    ".env.production",
    ".env.development",
    "credentials.json",
    "secrets.json",
    "google-services.json",
    "id_rsa",
    "id_ed25519",
    "local.properties",
}

FORBIDDEN_SUFFIXES = (
    ".pem",
    ".p12",
    ".pfx",
    ".jks",
    ".keystore",
)

# Patterns that should never appear in a public Macroid checkout.
CONTENT_PATTERNS = [
    (re.compile(r"BEGIN (RSA |OPENSSH |EC |DSA )?PRIVATE KEY"), "private key block"),
    (re.compile(r"tskey-auth-[A-Za-z0-9]{20,}"), "Tailscale auth key"),
    (re.compile(r"tskey-api-[A-Za-z0-9]{20,}"), "Tailscale API key"),
    (re.compile(r"AKIA[0-9A-Z]{16}"), "AWS access key id"),
]

SKIP_DIR_NAMES = {
    ".git",
    ".build",
    "build",
    ".gradle",
    "DerivedData",
    "node_modules",
    ".venv",
    "venv",
    "__pycache__",
}


def tracked_files() -> list[Path]:
    raw = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT)
    if not raw:
        return []
    return [ROOT / Path(item) for item in raw.decode().split("\0") if item]


def main() -> int:
    failures: list[str] = []
    files = tracked_files()
    if not files:
        print("hygiene: no tracked files")
        return 0

    for path in files:
        name = path.name
        if name in FORBIDDEN_NAMES:
            failures.append(f"{path.relative_to(ROOT)}: forbidden filename")
            continue
        if name.endswith(FORBIDDEN_SUFFIXES):
            failures.append(f"{path.relative_to(ROOT)}: forbidden secret-like suffix")
            continue
        if not path.is_file():
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        for pattern, label in CONTENT_PATTERNS:
            if pattern.search(text):
                failures.append(f"{path.relative_to(ROOT)}: matched {label}")

    if failures:
        print("hygiene check failed (public repo must not contain secrets):", file=sys.stderr)
        for item in failures:
            print(f"  - {item}", file=sys.stderr)
        return 1

    print(f"hygiene: {len(files)} tracked files clean")
    return 0


if __name__ == "__main__":
    sys.exit(main())
