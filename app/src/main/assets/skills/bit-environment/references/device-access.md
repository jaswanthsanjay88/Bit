# Device Execution and Privileges

## Four Independent Questions

Before diagnosing permission or execution errors, separate four independent layers:

1. Is the **Linux PRoot environment** installed and reachable (`env_status`)?
2. Which **UID / execution tier** runs the command (ordinary app UID inside PRoot vs Android shell/device-owner bridge)?
3. Does the active **harness approval mode** (`ASK_EVERY_TIME`, `PLAN_ACT_VERIFY`, `TURBO`) allow the tool call?
4. Does Android OS / SELinux / scoped storage permit that specific target path or action?

Never assume that a connected privileged bridge automatically grants POSIX write access inside app-private data, or that PRoot fake UID 0 grants real Android root on the host OS.

## App UID & PRoot (Fake Root) vs Real Android Privileges

- Inside `shell` (`workspace_shell`), PRoot presents UID 0 inside the Linux container so `apt`/`apk`/compilers operate smoothly. That fake UID 0 applies **only** inside the PRoot rootfs and does **not** confer Android host root (`su`).
- Real Android host/device actions outside the workspace are strictly separate:
  - **Shared storage (`/sdcard`)**: Check with `request_storage_access` before writing/reading outside app-private storage if storage permission is uncertain.
  - **Device Owner bridge (`device_owner_shell`)**: Only works when BIT is explicitly authorized via Dhizuku. Do not invent or probe bypasses if unavailable.
  - **Read screen (`read_screen`)**: Only works when BIT's Accessibility / Assistant screen-share session is active.

## Access & Approval Gates

- **OFFLINE mode**: Restricts shell/network tools; operates as pure on-device conversation with allowed local/memory tools.
- **ASK_EVERY_TIME / PLAN_ACT_VERIFY / TURBO**: Controls whether mutating file edits, shell commands, package installs, and skill edits pause for user confirmation. Plan mode expects read-only exploration followed by `create_plan`.
- If a command or tool is blocked because an Android permission or device bridge is missing, ask the user to grant it in system settings and stop retrying the identical blocked action.

## Storage & Cross-Boundary Failures

- PRoot/app-UID processes cannot read or modify other apps' `/data/data/<pkg>/` directories.
- Shared storage (`/sdcard`) fails when build tools expect POSIX symlinks (`--no-bin-links` for npm, or relocate build artifacts to `/workspace`).
- When a timeout or transport drop interrupts a mutation, inspect workspace files (`git_status`, `list_dir`, `bg_list`) before repeating the operation.
