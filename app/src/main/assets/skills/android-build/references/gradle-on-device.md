# Gradle Builds on the Device

Gradle works on-device only when the Android Gradle Plugin (AGP) can invoke an ARM64 `aapt2` binary and stays within the device's RAM ceiling. This route has more moving parts than Route A (`scripts/build-apk.sh`). Use Route A for simple plain-Java apps without external libraries.

## Prerequisites

1. Check the project first with `read_file`: root and app `build.gradle(.kts)`, `gradle/wrapper/gradle-wrapper.properties`, and `gradle/libs.versions.toml`. Note `compileSdk`, AGP version, Kotlin version, and required JDK (typically JDK 17 or JDK 21 for AGP 8+).
2. Run `env_status` and inspect PRoot tools via `shell`:
   ```sh
   java -version; command -v aapt2; ls "${ANDROID_HOME:-/root/android-sdk}/platforms"
   ```
3. If OpenJDK, Gradle, or `android.jar` is missing, call `android_sdk_install` with `platform` matching the project's `compileSdk` (33–35). If `aapt2` is missing, search and install it via `pkg_search` / `pkg_install` inside PRoot.

## Environment Setup

Run these in the same command (or write `local.properties` if absent):

```sh
export ANDROID_HOME="${ANDROID_HOME:-/root/android-sdk}"
[ -f local.properties ] || printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
```

`local.properties` is machine-specific — ensure it is listed in `.gitignore` and never commit it.

## SDK Licenses & Platforms

AGP may download missing SDK components during the first build, which requires an accepted Google Android SDK license. Never accept licenses silently on the user's behalf:

1. Call `ask_user`: `"Gradle requires accepting Google's Android SDK License on this device. Accept it now?"`
2. Only after confirmation:
   ```sh
   mkdir -p "$ANDROID_HOME/licenses"
   echo "24333f8a63b6825ea9c5514f83c2829b004d1fee" > "$ANDROID_HOME/licenses/android-sdk-license"
   ```
3. If Gradle reports `platforms/android-NN` as incomplete or corrupt, delete that directory and re-run so AGP can fetch a clean copy (note: the standalone `android.jar` from `android_sdk_install` is primarily for Route A).

## On-Device Build Command

Use safe memory caps and override `aapt2` with PRoot's native ARM64 binary:

```sh
./gradlew :app:assembleDebug \
  -Pandroid.aapt2FromMavenOverride="$(command -v aapt2)" \
  --no-daemon \
  -Dorg.gradle.jvmargs=-Xmx1536m \
  -Dorg.gradle.workers.max=2 \
  -Dorg.gradle.native=false \
  -Dorg.gradle.vfs.watch=false \
  -Dkotlin.compiler.execution.strategy=in-process
```

- **No `gradlew`?** Invoke `gradle` directly with the same flags if installed in PRoot.
- **Memory sizing**: Check `grep MemTotal /proc/meminfo`. With >= 8 GB RAM you may use `-Xmx2g`; with ~6 GB keep `-Xmx1536m`; below 4 GB warn the user that heavy Compose/Kotlin builds risk OOM kill and suggest Route A.
- **Long builds**: Use `shell_background` + `bg_list` to monitor first-run dependency downloads, and advise staying on Wi-Fi / keeping BIT active.
- **Other variants/modules**: Change the task (e.g. `:app:testDebugUnitTest`, `:app:compileDebugKotlin`, `:feature:assembleRelease`), keeping the override and memory flags.

## Outputs

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Release AAB (Google Play): `./gradlew :app:bundleRelease ...` → `app/build/outputs/bundle/release/app-release.aab`
- Release APK: `app/build/outputs/apk/release/`

## Failure Guide

| Error Symptom | Root Cause & Action |
|---|---|
| `AAPT2 ... Daemon startup failed`, `Exec format error`, `Syntax error: word unexpected` | AGP executed an x86 `aapt2` binary. Ensure `-Pandroid.aapt2FromMavenOverride="$(command -v aapt2)"` resolves to an ARM64 binary. |
| `SDK location not found` | Export `ANDROID_HOME` and generate `local.properties`. |
| `License for package ... not accepted` | Prompt with `ask_user`, then write `$ANDROID_HOME/licenses/android-sdk-license` after confirmation. |
| `Could not resolve` / `Could not find ...` | Network issue or bad Maven coordinate. Retry once; inspect `libs.versions.toml` / repositories if persistent. |
| Exit 137 / `OutOfMemoryError` / killed | Reduce `-Xmx` (e.g. `-Xmx1024m`), set `-Dorg.gradle.workers.max=1`, close background apps. |
| `Unsupported class file major version` | Project expects a different JDK. Check `pkg_search openjdk` and configure `JAVA_HOME`. |
| `Failed to load native library` | Always keep `-Dorg.gradle.native=false` in PRoot. |

Fix the first real compiler or configuration error, then re-run and verify exit code 0.
