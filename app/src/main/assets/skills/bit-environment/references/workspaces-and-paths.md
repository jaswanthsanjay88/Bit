# Workspaces and Runtime Paths

## Ownership and Scope

- A BIT session binds to its assigned workspace under `/workspace`. Paths passed to file tools should be relative to the selected workspace root (or anchored cleanly inside `/workspace`).
- Read `AGENTS.md`, `CLAUDE.md`, or `README` in the project root before modifying code. A cached repo summary never substitutes for reading the actual files you plan to edit.
- Use `file_info` for metadata and `read_image` for image inspection rather than guessing file state from directory listings.

## Filesystem Kinds

- **Isolated Linux PRoot workspaces**: Mounted at `/workspace` inside BIT's PRoot sandbox with a real POSIX directory inside app-private storage (`filesDir`). Executable bits, symlinks (via PRoot link2symlink), Python venvs, Node, Git, and compilers work normally here.
- **Shared / imported Android storage (`/sdcard`, Download, Documents)**: Governed by Android scoped storage (`request_storage_access` checks All Files Access). Shared storage typically lacks POSIX execute permissions (`chmod +x`) and symlinks. Keep active compilation/build trees inside `/workspace`, not `/sdcard`.

## Where Runtime State Lives

| Location | Purpose and Access |
|---|---|
| `/workspace` | Active project root for file tools and `shell` / `workspace_shell` |
| `/skills/<slug>/` | Unpacked skill assets (`SKILL.md`, `references/`, `scripts/`, `templates/`) synced from BIT's APK and user skill directory |
| `/root/android-sdk/` | PRoot `ANDROID_HOME` (`platforms/android-<api>/android.jar`) installed via `android_sdk_install` |
| `.bit/` (or `.harness/`) | Local agent artifacts (`lsp.json`, `.bit/progress.md`, workspace metadata) |
| App files `filesDir/skills/` | Persistent user/edited skills synced to PRoot `/skills/` |
| App files `filesDir/memory/` | Memory Vault v2 markdown files (`memory_read`, `memory_write`) |

## Skills

- `skills_list` discovers installed built-in and user skills.
- `skill_view(name="...", file="references/...")` loads Level 2 (`SKILL.md`) and Level 3 supporting files (`references/`, `templates/`, `scripts/`).
- `skill_manage` creates (`action="create"`), enables, disables, or removes user-custom skills on disk; it never mutates immutable APK assets.
