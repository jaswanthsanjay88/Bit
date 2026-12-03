# Recovery and Diagnostics

## Read the Actual Evidence First

Always anchor debugging to the first concrete error line returned by a tool:

- `env_status` — Authoritative check for Android OS/API level, device model, storage, active workspace root, installed PRoot toolchains (`java`, `gradle`, `node`, `python`, `git`), and Android SDK presence.
- `doctor` — Checks Git configuration, SSH/GitHub authentication readiness, and workspace setup without leaking secrets.
- `read_logcat` — Reads recent Android runtime logs filtered by package name, tag, level, buffer, or keyword.
- `read_tool_output` — Retrieves earlier truncated or full tool outputs from the active conversation by call/output reference.

Distinguish compiler/syntax errors from missing binaries (`exit 127`), permission denials (`EACCES`), OOM kills (`exit 137`), timeouts, and upstream API errors. Never retry the exact same failing command unchanged.

## Workspace File Recovery & Undo

- BIT records local file snapshots and supports `ShadowGit` turn checkpoints alongside regular Git.
- Use `file_history` to list recorded prior revisions for a path, then `file_restore` to roll back an unintended edit without discarding unrelated uncommitted work via `git reset --hard`.
- Inspect target files before restoring and verify changes afterwards with `git_diff` or `read_file`.

## Background Processes & Partial Runs

- Foreground `shell` commands have bounded timeouts; a timeout kills the child process group but leaves written files on disk. Inspect directory state (`list_dir` / `git_status`) before re-running mutating commands.
- Long-running servers started with `shell_background` appear in `bg_list` with job IDs and log paths; check existing jobs before starting duplicates and clean up finished processes with `bg_kill`.
- When reporting partial results after an interruption or error, cite the exact failing step, exit code, and verified state on disk.
