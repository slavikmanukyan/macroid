# Releasing Macroid

Only tag a reviewed commit on main. A tag is public immediately, even when the GitHub release is still a draft.

1. Update Android versionName and versionCode in android/app/build.gradle.kts and the matching short version and build number in macos/Resources/Info.plist. Increase both build numbers for each update. Merge through a pull request.
2. Tag the merged commit. Replace the example version with the new version.

   ```sh
   git fetch origin main
   git tag -a v0.1.0 origin/main -m "Macroid 0.1.0"
   git push origin refs/tags/v0.1.0
   ```

3. Check [Release runs](https://github.com/slavikmanukyan/macroid/actions/workflows/release.yml). The workflow validates the tag and versions, runs CI, builds the unsigned APK and universal disk image, then creates a draft with the disk image and generated notes. CI artifacts expire after seven days.
4. On the signing Mac, use JDK 17, Android SDK Build Tools 35.0.0, Python 3 and authenticated GitHub CLI. Use the command in the successful workflow summary, replacing RUN_ID with its numeric ID.

   ```sh
   python3 scripts/sign-release.py v0.1.0 RUN_ID
   ```

   The helper checks the run against the tag, matches the disk image with the draft, checks APK identity and alignment, signs locally, verifies the certificate fingerprint, then attaches the APK and SHA256SUMS.txt. It never publishes the draft. It will not overwrite existing assets.

5. Download all three files to an empty directory and run `shasum -a 256 -c SHA256SUMS.txt`. Test installation, pairing, clipboard and transfers on both platforms. Review the notes and signing disclosure before publishing manually.

## Signing

Keep the original Android keystore and release.properties in ~/.macroid with an encrypted backup. The properties file contains storeFile, storePassword, keyAlias and keyPassword as plain key=value lines. Never commit these files. MACROID_SIGNING_PROPERTIES can point to a different local file. A different key will prevent existing users from updating.

The Mac app uses an ad hoc signature. Gatekeeper can block downloaded builds. For general distribution, sign with Developer ID and notarize the app and disk image before publishing. Keep source build instructions available.

## Mac installer

Run `scripts/package-mac.sh` with Xcode and Python 3.11 or newer. The script creates an isolated environment for the pinned DMG tools. It mounts the finished image read-only and checks the app signature, bundled icon, Finder layout files and Applications shortcut.

To regenerate the checked-in Mac icons after changing the artwork, run these commands from the repository root.

```sh
stage=$(mktemp -d)
mkdir "$stage/AppIcon.iconset"
swift scripts/dmg/artwork.swift "$stage" --icons
iconutil -c icns "$stage/AppIcon.iconset" -o macos/Resources/AppIcon.icns
cp "$stage/AppIcon.iconset/icon_512x512"@2x.png macos/Resources/AppIcon-1024.png
cp "$stage/AppIcon.iconset/icon_128x128.png" macos/Resources/AppIcon-128.png
```
