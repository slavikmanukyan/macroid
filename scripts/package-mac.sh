#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/../macos"
version=$(/usr/libexec/PlistBuddy -c 'Print CFBundleShortVersionString' Resources/Info.plist)
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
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
ln -s /Applications "$stage/Applications"
image="../dist/Macroid-$version.dmg"
hdiutil create -ov -volname Macroid -srcfolder "$stage" -format UDZO "$image"
hdiutil verify "$image"
