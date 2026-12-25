#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/../macos"
version=$(/usr/libexec/PlistBuddy -c 'Print CFBundleShortVersionString' Resources/Info.plist)
stage=$(mktemp -d)
mount="$stage/volume"
cleanup() {
    if [[ "$mounted" == yes ]]; then hdiutil detach "$mount" || return 1; fi
    rm -rf "$stage"
}
mounted=no
trap cleanup EXIT
app="$stage/Macroid.app"
mkdir -p "$app/Contents/MacOS" "$app/Contents/Resources" ../dist
swift build -c release --arch arm64 --arch x86_64
bin=$(swift build -c release --arch arm64 --arch x86_64 --show-bin-path)
cp "$bin/Macroid" "$app/Contents/MacOS/"
archs=$(lipo -archs "$app/Contents/MacOS/Macroid")
[[ " $archs " == *" arm64 "* && " $archs " == *" x86_64 "* ]] || exit 1
cp Resources/Info.plist "$app/Contents/"
cp Resources/AppIcon.icns "$app/Contents/Resources/"
codesign --force --sign - "$app"
codesign --verify --strict "$app"
swift ../scripts/dmg/artwork.swift "$stage"
python3 -m venv "$stage/tools"
"$stage/tools/bin/python" -m pip install --disable-pip-version-check -q -r ../scripts/dmg/requirements.txt
image="../dist/Macroid-$version.dmg"
"$stage/tools/bin/dmgbuild" -s ../scripts/dmg/settings.py -D "stage=$stage" Macroid "$image"
hdiutil verify "$image"
hdiutil attach -readonly -nobrowse -noautoopen -mountpoint "$mount" "$image"
mounted=yes
[[ "$(readlink "$mount/Applications")" == /Applications ]]
[[ -f "$mount/.DS_Store" && -f "$mount/.background.tiff" ]]
codesign --verify --strict "$mount/Macroid.app"
cmp Resources/AppIcon.icns "$mount/Macroid.app/Contents/Resources/AppIcon.icns"
