# Release Builds for GitHub and Google Play

## Artifact Formats

| Destination | Output File | Build Route |
|---|---|---|
| GitHub Releases, direct sideload | Signed APK | Route A (`build-apk.sh`) or Gradle (`assembleRelease`) |
| Google Play Store | Signed AAB | Gradle only (`bundleRelease`) |

Route A produces APKs only. If the user needs a Google Play `.aab`, explain that Gradle (`Route B`) is required.

## Release Signing Keys

- `build-apk.sh` auto-generates `$HOME/.android/debug.keystore` for debug builds. Never ship a debug-signed APK as a release.
- Create a release keystore only when requested, and store it **outside** the workspace repository (e.g. `$HOME/.android/release.jks`), never inside project source control.
- Generate the keystore password to a `0600` file rather than embedding it on command lines or chat output:

```sh
mkdir -p "$HOME/.android" && umask 077
head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n' > "$HOME/.android/release.pass"
KS_PASS=$(cat "$HOME/.android/release.pass")
export KS_PASS
keytool -genkeypair -keystore "$HOME/.android/release.jks" -alias release \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass:env KS_PASS -keypass:env KS_PASS -dname "CN=<app or developer name>"
```

- Remind the user where both `release.jks` and `release.pass` live and to back them up safely outside the device (losing the key prevents publishing future updates).
- Route A signed release APK:
  ```sh
  KEYSTORE="$HOME/.android/release.jks" KS_ALIAS=release KS_PASS=$(cat "$HOME/.android/release.pass") \
    VERSION_CODE=<n> VERSION_NAME=<x.y> sh build-apk.sh
  ```
- Route B (Gradle): read keystore path, alias, and passwords from environment variables in `signingConfigs`, never from committed files.

## Google Play Checklist

- Requires an `.aab`, unique `applicationId`, and strictly increasing `versionCode` + updated `versionName`.
- Recommend Google Play App Signing so an upload key loss can be recovered in Play Console.
- First-time store listing, content rating, data safety forms, and Play Console upload are manual user steps in Google Play Console; the agent prepares the signed artifact and release notes.
- Check current Google Play `targetSdk` requirements rather than assuming an older API level.

## GitHub Releases

- Use BIT's Git tools to commit source cleanly. Ensure `build/`, `local.properties`, `*.jks`, `*.keystore`, and `*.pass` are ignored by `.gitignore`.
- Never push code, create GitHub releases, or upload release assets without explicit user request and confirmation.
