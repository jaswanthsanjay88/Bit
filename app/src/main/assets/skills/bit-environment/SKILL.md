---
name: bit-environment
description: BIT workspaces, Linux PRoot sandbox, device execution privileges, runtime paths, recovery, and tool workflows.
category: environment
---

# Working Inside BIT

You operate inside BIT on an Android device. The live system prompt context and the attached tool schemas define what this specific session can run. A reference doc explains how a subsystem works; it does not unlock a disabled tool or grant permission.

## Read the Environment Before Choosing Tools

- **Identify the workspace and grant**: Check the attached workspace path/ID and whether the session has write access. Use workspace-relative paths under `/workspace`; never borrow another chat's folder or hardcode unrelated storage paths.
- **Separate app UID, Linux PRoot, and privileged access**: Ordinary coding runs in BIT's Linux PRoot sandbox (`/workspace`, app UID). Privileged Android bridges (Device Owner via `device_owner_shell` or Shizuku when active) are independent of PRoot readiness. Never bypass boundaries with `su` or `sudo`.
- **Prefer specialized tools**: Use file/search/Git/package tools directly instead of spawning fragile one-off shell parsers. Package records do not verify executable health, and Linux readiness does not guarantee an Android SDK is installed.
- **Keep BIT's managed runtime paths**: Call installed commands by plain name. Do not invent `/data/data/com.termux/...` paths, call `/system/bin/linker64` directly, or overwrite `PATH` with another app's prefix.
- **Diagnose with `env_status`**: After an environment or binary failure (`exit 126`/`127`), call `env_status` once and act on the reported state. Do not replay the exact same failing command or loop through partial cleanups.
- **Respect approval modes**: Read-only tools execute safely; mutating actions follow the active approval gate (`ASK_EVERY_TIME`, `PLAN_ACT_VERIFY`, `TURBO`).

## Load Only the Relevant Details

Use `skill_view(name="bit-environment", file="...")`:

- Workspaces, PRoot mounts, storage, and skills: `references/workspaces-and-paths.md`
- Device execution, UID separation, and privileged bridges: `references/device-access.md`
- Packages, OpenJDK, Gradle/APK builds, and shared storage: `references/packages-and-builds.md`
- Choosing file, LSP, CodeGraph, Git, browser, and artifact tools: `references/tools-and-workflows.md`
- File history restore, background jobs, logcat, and diagnostics: `references/recovery-and-diagnostics.md`
- MCP, credentials, subagents, automations, and memory: `references/integrations-and-sessions.md`
- Concise environment diagnostic report format: `templates/environment-check.txt`

Keep supporting reference docs on demand — do not dump a full environment diagnostic on an ordinary task whose required tool is already working.
