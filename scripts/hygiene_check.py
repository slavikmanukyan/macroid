#!/usr/bin/env python3
"""Refuse secrets, env files, private keys, and real tailnet identifiers."""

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
    "release.properties",
}

FORBIDDEN_SUFFIXES = (
    ".pem",
    ".p12",
    ".pfx",
    ".jks",
    ".keystore",
)

CONTENT_PATTERNS = [
    (re.compile(r"BEGIN (RSA |OPENSSH |EC |DSA )?PRIVATE KEY"), "private key block"),
    (re.compile(r"tskey-auth-[A-Za-z0-9]{8,}"), "Tailscale auth key"),
    (re.compile(r"tskey-api-[A-Za-z0-9]{8,}"), "Tailscale API key"),
    (re.compile(r"AKIA[0-9A-Z]{16}"), "AWS access key id"),
    (re.compile(r"ghp_[A-Za-z0-9]{20,}"), "GitHub personal access token"),
    (re.compile(r"gho_[A-Za-z0-9]{20,}"), "GitHub OAuth token"),
    (re.compile(r"github_pat_[A-Za-z0-9_]{20,}"), "GitHub fine-grained PAT"),
    (re.compile(r"xox[baprs]-[A-Za-z0-9-]{10,}"), "Slack token"),
    (re.compile(r"sk-(?:live|proj|ant)-[A-Za-z0-9_-]{10,}"), "API secret key"),
    (re.compile(r"AIza[0-9A-Za-z_-]{20,}"), "Google API key"),
]

# Documented public examples only.
ALLOWED_CGNAT_IPS = {
    "100.64.0.0",  # CIDR prefix 100.64.0.0/10
    "100.64.0.10",  # generic example node
    "100.100.100.100",  # Tailscale LocalAPI (public documentation)
    "100.63.0.10",  # documented invalid: below 100.64.0.0/10
    "100.128.0.10",  # documented invalid: above 100.64.0.0/10
    "100.64.0.999",  # documented invalid: octet > 255
    "100.64.00.10",  # documented invalid: leading-zero octet
    "100.127.255.255",  # last address in 100.64.0.0/10
}

ALLOWED_TS_NET_HOSTS = {
    "ts.net",
    "tailnet.ts.net",
    "my-mac.tailnet.ts.net",
    "my-phone.tailnet.ts.net",
}

ALLOWED_EMAIL_DOMAINS = {
    "example.com",
    "example.org",
    "example.net",
    "macroid.dev",
}

CGNAT_IP = re.compile(r"\b(100\.\d{1,3}\.\d{1,3}\.\d{1,3})\b")
TS_NET_HOST = re.compile(r"\b((?:[a-z0-9-]+\.)+ts\.net)\b", re.IGNORECASE)
EMAIL = re.compile(r"\b[A-Za-z0-9._%+-]+@([A-Za-z0-9.-]+\.[A-Za-z]{2,})\b")

SKIP_SUFFIXES = {".jar", ".png", ".jpg", ".webp", ".zip", ".aab", ".apk"}


def tracked_files() -> list[Path]:
    raw = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT)
    if not raw:
        return []
    return [ROOT / Path(item) for item in raw.decode().split("\0") if item]


def scan_text(rel: Path, text: str, failures: list[str]) -> None:
    for pattern, label in CONTENT_PATTERNS:
        if pattern.search(text):
            failures.append(f"{rel}: matched {label}")

    for match in CGNAT_IP.finditer(text):
        ip = match.group(1)
        if ip not in ALLOWED_CGNAT_IPS:
            failures.append(f"{rel}: non-example Tailscale IPv4 {ip}")

    for match in TS_NET_HOST.finditer(text):
        host = match.group(1).lower().rstrip(".")
        if host not in ALLOWED_TS_NET_HOSTS:
            failures.append(f"{rel}: non-example MagicDNS host {host}")

    for match in EMAIL.finditer(text):
        domain = match.group(1).lower()
        if domain not in ALLOWED_EMAIL_DOMAINS:
            failures.append(f"{rel}: email address ({match.group(0)})")


def main() -> int:
    failures: list[str] = []
    files = tracked_files()
    if not files:
        print("hygiene: no tracked files")
        return 0

    for path in files:
        name = path.name
        rel = path.relative_to(ROOT)
        if name in FORBIDDEN_NAMES:
            failures.append(f"{rel}: forbidden filename")
            continue
        if name.endswith(FORBIDDEN_SUFFIXES):
            failures.append(f"{rel}: forbidden secret-like suffix")
            continue
        if path.suffix.lower() in SKIP_SUFFIXES or not path.is_file():
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        scan_text(rel, text, failures)

    if failures:
        print("hygiene check failed (public repo must not contain secrets):", file=sys.stderr)
        for item in failures:
            print(f"  - {item}", file=sys.stderr)
        return 1

    print(f"hygiene: {len(files)} tracked files clean")
    return 0


if __name__ == "__main__":
    sys.exit(main())
