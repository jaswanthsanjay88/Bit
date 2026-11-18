---
name: workspace-shell
description: Linux PRoot shell environment operations, package management (apk/apt), background daemon execution, and terminal verification.
category: tools
---

# Workspace PRoot Shell Guide

## When to Use
- Executing bash, ash, or POSIX shell commands inside the on-device Linux PRoot environment (`/workspace`).
- Installing tools and packages via `apk` (Alpine) or `apt` (Ubuntu/Debian) such as `git`, `python3`, `nodejs`, `npm`.
- Checking toolchain status, compiler availability, and running build scripts or tests.
- Inspecting workspace files, running git commands, and executing automated verification loops.

## When NOT to Use
- Interacting with host Android system settings or non-workspace files.
- Running GUI desktop applications requiring an X11/Wayland display server unless configured with VNC.

## Step-by-Step Procedure
1. **Environment & PATH Verification**:
   - Execute commands via the `workspace_shell` tool in the PRoot environment: `uname -a && id`.
   - Ensure binaries are accessible on PATH: `echo $PATH`. Default PATH includes `/usr/local/bin`, `/usr/bin`, `/bin`, and `/root/.local/bin`.
   - Verify essential developer tools:
     ```bash
     node -v && npm -v && git --version && python3 --version
     ```
2. **Package Installation**:
   - For Alpine:
     ```bash
     apk update && apk add --no-cache <package-name>
     ```
   - For Ubuntu / Debian:
     ```bash
     export DEBIAN_FRONTEND=noninteractive
     apt-get update && apt-get install -y --no-install-recommends <package-name>
     ```
3. **Structured Command Execution**:
   - Observe exit codes: exit code 0 indicates success, non-zero indicates failure.
   - Redirect verbose outputs or paginate using `head`, `tail`, or `grep` to keep output concise.
   - For background services (e.g. web servers), run with `nohup <cmd> > /tmp/server.log 2>&1 &` or background runners.
4. **Clean Workspace Git Hygiene**:
   - Before editing files, review git status: `git status -s`.
   - After changes, verify diff: `git diff --stat`.

## Common Pitfalls
- **Android Hardlinks Restriction**: Some package installations fail if they attempt cross-device hardlinks. Use `--link2symlink` (handled by BIT's PRoot runner) or symbolic links (`ln -s`).
- **DNS Resolution Issues**: If `apk` or `apt` cannot resolve hostnames, verify `/etc/resolv.conf` contains reliable nameservers (`nameserver 1.1.1.1` and `nameserver 8.8.8.8`).
- **Long-Running Blocking Commands**: Never run blocking foreground server processes without an ampersand (`&`) or timeout; otherwise the tool call hangs until the timeout expires.

## Verification Step
Execute toolchain version check inside the workspace shell:
```bash
python3 --version && git --version && node -v && npm -v
```
Verify that all four return exit code 0 with valid versions.
