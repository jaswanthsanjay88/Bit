---
name: android-build
description: Assemble, test, and package Android projects with Gradle and diagnose compilation failures.
category: build
---

# Android Build & Gradle Engineering Guide

## When to Use
- Compiling, assembling, and packaging Android debug/release APKs or Android App Bundles (`.aab`).
- Running Android unit test suites (`./gradlew testDebugUnitTest`) and integration tests.
- Diagnosing Gradle dependency resolution failures, KSP symbol processing errors, and Kotlin compiler mismatches.
- Inspecting generated build artifacts in `app/build/outputs/apk/debug/` or `app/build/reports/tests/`.

## When NOT to Use
- Non-Android projects (use the relevant toolchain or `project-setup`).
- Modifying project dependencies without inspecting `gradle/libs.versions.toml` or `build.gradle.kts`.

## Step-by-Step Procedure
1. **Environment & JDK Verification**:
   - Check JDK compatibility: JDK 17 or JDK 21 required for AGP 8+.
   - Run `./gradlew -version` via `shell` tool to confirm Gradle daemon and Java runtime.
2. **Targeted Compilation**:
   - Run compilation first before full packaging: `./gradlew :app:compileDebugKotlin`.
   - To run targeted unit tests: `./gradlew :app:testDebugUnitTest --tests "com.bit.ClassName"`.
3. **Log & Diagnostic Analysis**:
   - If build fails, inspect error message, file name, line number, and unresolved references.
   - For multi-line errors or stack traces, run `./gradlew <task> --stacktrace --info`.
4. **Surgical Fixes**:
   - Apply minimal surgical code edits using `edit_file` or `multi_edit`. Never rewrite entire files unless corrupted.
   - If dependencies are missing, add to `gradle/libs.versions.toml` and reference in `app/build.gradle.kts`.
5. **Re-verification**:
   - Re-run the specific Gradle task to verify exit code 0.

## Exact Commands for this Environment
- Environment paths: Workspace root is `/workspace` (or project root `/workspace/<project_name>`).
- Gradlew executable: `./gradlew` in workspace root.
- Tools to use:
  - `read_file`: Inspect failing source files and `build.gradle.kts`.
  - `edit_file` / `multi_edit`: Make targeted code and configuration fixes.
  - `shell`: Run `./gradlew` commands.
- Approval implications:
  - Reading files and running read-only checks executes automatically.
  - Modifying build scripts or executing mutating shell commands requires user approval under `ASK_EVERY_TIME` or executes with pre-execution safety gates under `PLAN_ACT_VERIFY`.

## Common Failure Modes & Fixes
- **Daemon Memory / OOM**: Run with `-Dorg.gradle.jvmargs="-Xmx2048m -XX:+UseG1GC"` in `gradle.properties`.
- **KSP / Hilt Processor Errors**: Run `./gradlew clean :app:compileDebugKotlin` to clear stale generated code.
- **Dependency Version Conflicts**: Check `libs.versions.toml` for incompatible Kotlin/Compose compiler versions.
- **Proot Link Restrictions**: Ensure Gradle cache lives inside workspace or uses standard file copying.

## Verification Checklist
- [ ] `./gradlew compileDebugKotlin` exits with code 0.
- [ ] Unit tests pass: `./gradlew testDebugUnitTest`.
- [ ] Build artifact generated: `app/build/outputs/apk/debug/app-debug.apk` exists and is non-empty.
