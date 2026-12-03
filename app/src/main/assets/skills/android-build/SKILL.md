---
name: android-build
description: Set up, build, sign, install, and debug Android apps on this device with Gradle or direct build tools.
category: native
---

# Android Build & Gradle Engineering Guide

Build real APKs directly on the device without a PC, or diagnose Gradle and Kotlin compilation failures. Fix the first real error; do not clean everything first.

## When to Use
- Creating, building, signing, installing, or running an Android app on this phone.
- Compiling and packaging Android debug/release APKs or Android App Bundles (`.aab`).
- Running Android unit test suites (`./gradlew :app:testDebugUnitTest`).
- Diagnosing `assembleDebug`, SDK/manifest/aapt2/d8/duplicate class, KSP, or Kotlin compiler failures.
- Preparing a release APK or AAB for GitHub Releases or Google Play.

## When NOT to Use
- Non-Android projects (use the relevant toolchain or `project-setup`).
- Modifying project dependencies without inspecting `gradle/libs.versions.toml` or `build.gradle.kts`.
- App built and installed fine but crashes at runtime (use `android-crash`).
- Compose UI-only edits inside a buildable project (use `android-compose`).

## Step-by-Step Procedure

### 1. Get the Build Tools (Once)
1. Check current readiness: call `env_status`, then verify via `shell`:
   ```sh
   java -version; d8 --version; aapt2 version; ls "${ANDROID_HOME:-$HOME/android-sdk}/platforms"
   ```
   If all four respond and a matching `android.jar` platform exists, skip to step 2.
2. Otherwise call `android_sdk_install` (with `platform` set to the project's `compileSdk`, 33–35, default 35). That installs OpenJDK, Gradle, and `android.jar` inside BIT's Linux PRoot environment (`ANDROID_HOME=/root/android-sdk`). Use `pkg_search` / `pkg_install` if additional CLI tools (`aapt2`, `d8`, `apksigner`) are missing.
3. If the Linux PRoot environment itself is not installed yet, tell the user to install it in Settings → Workspaces, then re-check with `env_status`. Never tell the user to switch to a PC solely because a tool is missing.
4. Always verify binaries by running them (`--version`), not by checking package markers alone.

### 2. Pick the Build Route
- **Route A (No Gradle)**: Plain Java + XML apps or quick starter apps that do not need Kotlin, Jetpack Compose, or Maven dependencies. Builds in seconds.
  - Inspect template & build script with `skill_view(name="android-build", file="templates/hello-java/AndroidManifest.xml")` and `skill_view(name="android-build", file="scripts/build-apk.sh")`.
- **Route B (Gradle)**: Projects with `gradlew`, `build.gradle(.kts)`, Kotlin, Compose, AndroidX, or external dependencies. Read `skill_view(name="android-build", file="references/gradle-on-device.md")` before the first Gradle run.

### 3. Route A: Build Without Gradle
1. Copy `templates/hello-java/` (`AndroidManifest.xml`, `gitignore.txt` → `.gitignore`, `res/values/strings.xml`, `src/com/example/hello/MainActivity.java`) into `/workspace/<project>/`. Keep `package="..."` in `AndroidManifest.xml` synchronized with the folder under `src/`.
2. Copy `scripts/build-apk.sh` into the project root (or run it directly from `$SKILL_DIR/scripts/build-apk.sh`).
3. Run via `shell`: `sh build-apk.sh`. It invokes `aapt2`, `javac`, `d8`, appends `classes*.dex`, signs with a debug keystore, and verifies with `apksigner verify`. Confirm the output prints `APK: <path>`.
4. On failure, inspect the first real error (`file:line`), apply surgical fixes with `edit_file` / `multi_edit`, and re-run. Note: Route A supports plain Java + `libs/*.jar`; AARs, Kotlin, or AndroidX require Route B.

### 4. Route B: Gradle Verification & Targeted Fixes
1. Read `references/gradle-on-device.md` first for memory caps, `-Pandroid.aapt2FromMavenOverride`, and SDK license handling.
2. Run Kotlin compilation first: `./gradlew :app:compileDebugKotlin`, or unit tests `./gradlew :app:testDebugUnitTest --tests "com.bit.ClassName"`.
3. For full stack traces on failure, re-run with `--stacktrace --info`.
4. Apply minimal surgical edits using `edit_file` or `multi_edit`, then re-run to verify exit code 0.

### 5. Install, Launch & Release
- Copy built APKs to `/sdcard/Download/` when the user needs file-manager access.
- Install with `pm install -r <apk>` when privileged access (Shizuku / device-owner shell) is authorized, or ask the user to tap Install from their file manager. Confirm with `pm list packages <package>` before claiming installation succeeded.
- For signed release APKs or Play Store AABs, read `skill_view(name="android-build", file="references/release.md")`.

## Bundled References & Assets
- `references/gradle-on-device.md` — On-device Gradle flags, memory tuning, SDK license rules, and failure guide.
- `references/release.md` — Release signing, GitHub APK releases, and Google Play AAB checklist.
- `scripts/build-apk.sh` — Standalone POSIX shell builder (`aapt2` + `javac` + `d8` + `apksigner`).
- `templates/hello-java/` — Minimal Gradle-free Java + XML starter project.

## Pitfalls
- Use BIT's PRoot SDK path (`${ANDROID_HOME:-$HOME/android-sdk}`, typically `/root/android-sdk`), never `/data/data/com.termux/...` or `/sdcard` for executables/symlinks.
- Never run desktop x86 Android build-tools binaries inside ARM64 PRoot. Use PRoot's native aarch64 `aapt2` with `-Pandroid.aapt2FromMavenOverride="$(command -v aapt2)"`.
- Keep `resources.arsc` uncompressed and 4-byte aligned for `targetSdk >= 30` (do not re-zip with `zip` or `jar cf`).
- Never accept Android SDK licenses silently without user approval.
- Verify the build artifact (`app/build/outputs/apk/debug/app-debug.apk` or `build/<package>.apk`), `apksigner verify`, and unit test / install output before claiming success.
