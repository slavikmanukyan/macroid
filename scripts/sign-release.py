"""Sign an APK from a successful tag build and complete a GitHub draft locally."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

REPO = "slavikmanukyan/macroid"
CERT = "f5ee4a5ddda105cea08517e2cf2aac9f631ac62519e2c6220f12cbecc86cf06d"


def output(*args):
    return subprocess.check_output(args, text=True).strip()


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def sign(apk, destination, version):
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    tools = sdk / "build-tools/35.0.0"
    package = output(tools / "aapt", "dump", "badging", apk).splitlines()[0]
    require(package.startswith("package: name='dev.macroid' ") and
            f"versionName='{version}'" in package, "Unexpected Android package or version")
    subprocess.run([tools / "zipalign", "-c", "4", apk], check=True)
    config = Path(os.environ.get("MACROID_SIGNING_PROPERTIES", Path.home() / ".macroid/release.properties"))
    props = dict(line.split("=", 1) for line in config.read_text().splitlines()
                 if line and not line.startswith("#"))
    signer = tools / "apksigner"
    subprocess.run([signer, "sign", "--ks", config.parent / props["storeFile"],
                    "--ks-key-alias", props["keyAlias"], "--ks-pass", "env:STORE_PASS",
                    "--key-pass", "env:KEY_PASS", "--out", destination, apk],
                   env=dict(os.environ, STORE_PASS=props["storePassword"], KEY_PASS=props["keyPassword"]),
                   check=True)
    details = output(signer, "verify", "--verbose", "--print-certs", destination)
    require(f"Signer #1 certificate SHA-256 digest: {CERT}" in details,
            "Unexpected signing certificate")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag")
    parser.add_argument("run_id", type=int)
    args = parser.parse_args()
    tag = args.tag
    require(re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", tag), "Invalid tag")
    run = json.loads(output("gh", "api", f"repos/{REPO}/actions/runs/{args.run_id}"))
    commit = output("gh", "api", f"repos/{REPO}/commits/{tag}", "--jq", ".sha")
    require(run["path"] == ".github/workflows/release.yml" and run["event"] == "push"
            and run["conclusion"] == "success" and run["head_sha"] == commit
            and run["head_branch"] == tag, "Expected a successful Release run for this tag")
    version = tag[1:]
    image = f"Macroid-{version}.dmg"
    with tempfile.TemporaryDirectory() as folder:
        root = Path(folder)
        for name in ("android-unsigned", "macos"):
            subprocess.run(["gh", "run", "download", str(args.run_id), "-R", REPO,
                            "-n", name, "-D", root], check=True)
        unsigned = root / "app-release-unsigned.apk"
        apk = root / f"Macroid-{version}.apk"
        dmg = root / image
        require(unsigned.is_file() and dmg.is_file(), "Missing build artifacts")
        releases = json.loads(output("gh", "api", f"repos/{REPO}/releases?per_page=100"))
        draft = next((r for r in releases if r["draft"] and r["tag_name"] == tag), None)
        digest = hashlib.sha256(dmg.read_bytes()).hexdigest()
        require(draft and any(a["name"] == image and a.get("digest") == "sha256:" + digest
                              for a in draft["assets"]),
                "Expected a draft with the matching disk image")
        sign(unsigned, apk, version)
        sums = root / "SHA256SUMS.txt"
        sums.write_text("".join(f"{hashlib.sha256(item.read_bytes()).hexdigest()}  {item.name}\n"
                                for item in (apk, dmg)))
        subprocess.run(["gh", "release", "upload", tag, "-R", REPO, apk, sums], check=True)


if __name__ == "__main__":
    main()
