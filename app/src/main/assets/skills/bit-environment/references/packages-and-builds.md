# Linux Packages, SDKs, and Builds

## What the Linux Environment Is

BIT runs an embedded ARM64 Linux PRoot rootfs inside app-private storage (Alpine with `apk`, or Debian/Ubuntu with `apt-get`). It is self-contained and does not depend on Termux or desktop containers.

- Inspect distro and installed toolchains first with `env_status` or `cat /etc/os-release | head -3`.
- Install Linux CLI packages cleanly with `pkg_search` → `pkg_install`, and verify what is installed with `pkg_list`.
- Always pass non-interactive flags (`-y`, `--no-input`) when running CLI package managers inside `shell`, and never use `apk` on Debian or `apt-get` on Alpine.
- Never reference `/data/data/com.termux/...` or invoke `/system/bin/linker64` manually.

## Android APK Builds & SDKs

Load the `android-build` skill (`skill_view(name="android-build")`) for APK workflows.

- **Missing Java / Gradle / SDK platform**: Call `android_sdk_install(platform=35)`. This installs OpenJDK, Gradle, and `android.jar` inside PRoot (`ANDROID_HOME=/root/android-sdk`).
- **Missing native resource/dex tools**: Use `pkg_search` / `pkg_install` to check `aapt2`, `d8`, or `apksigner` when running Route A (`scripts/build-apk.sh`), or confirm native ARM64 `command -v aapt2` for Gradle builds (`-Pandroid.aapt2FromMavenOverride`).
- **Verify real execution, not markers**: Run `java -version`, `gradle --version`, `aapt2 version`, or the build command itself. A directory existing on disk is not proof the binary executes cleanly on ARM64.
- **Desktop x86 binaries**: Never download upstream x86/x86_64 Google `build-tools` zips into PRoot; they fail with `Exec format error`. Always use PRoot native ARM64 tools.

## Shared Storage & Python Environments

- Keep source builds, `node_modules`, and virtual environments inside `/workspace` where symlinks and execute bits work.
- For Python on modern Debian/Ubuntu/Alpine (PEP 668), create a workspace venv (`python3 -m venv .venv && . .venv/bin/activate`) inside the same `shell` invocation before `pip install`.
- On basic `exit 126`/`127` command-not-found errors, inspect `env_status` once and install the missing binary with `pkg_install` rather than reinstalling the whole rootfs.
