---
name: project-setup
description: Initialize new workspaces, repository directory structures, dependency manifests, and config files.
category: setup
---

# Project Setup & Workspace Initialization Guide

## When to Use
- Initializing a fresh project workspace, subproject, or microservice module.
- Generating standard scaffold manifests: `build.gradle.kts`, `package.json`, `pyproject.toml`, `CMakeLists.txt`, `Cargo.toml`.
- Creating directory hierarchies and scaffolding initial `.gitignore`, `README.md`, and `AGENTS.md` instructions.
- Establishing linting, formatting, and test configurations for a new codebase.

## When NOT to Use
- Modifying already established architectures without user request.
- Overwriting existing project configuration files that contain active user customizations.

## Step-by-Step Procedure
1. **Directory Discovery & Validation**:
   - Inspect target directory layout using `list_dir` or `search_files`.
   - Verify workspace root path: `/workspace/<project_name>`.
2. **Directory Structure Creation**:
   - Create standard directory hierarchy using `create_dir` (e.g. `src/main/kotlin`, `src/test/kotlin`, `res/`).
3. **Scaffolding Essential Configuration**:
   - Scaffold `.gitignore` appropriate for the stack using `write_file`.
   - Create foundational project documentation: `README.md` and `AGENTS.md` (defining architecture and coding rules).
   - Write build manifests (`build.gradle.kts` / `package.json` / `pyproject.toml`).
4. **Smoke Verification**:
   - Run initial smoke build or dry-run test command via `shell`.
   - Ensure clean exit code 0 and verify generated files.

## Exact Commands for this Environment
- Environment paths: Base workspace `/workspace`, tool binaries `/usr/local/bin`, `/bin`.
- Tools to use:
  - `create_dir`: Create project folders.
  - `write_file`: Generate new manifest files.
  - `list_dir`: Verify created directory tree.
  - `shell`: Run `git init`, `npm init`, or gradle wrapper generation.
- Approval implications:
  - Directory and file creation triggers approval dialog in `ASK_EVERY_TIME` mode. Under `PLAN_ACT_VERIFY`, create operations proceed following plan confirmation.

## Common Failure Modes & Fixes
- **Directory Collision**: Check if folder already exists before calling `create_dir`.
- **Missing Wrapper**: In Gradle projects, ensure `gradle/wrapper/gradle-wrapper.properties` is present.
- **Permission Errors in PRoot**: Do not attempt to write outside `/workspace` or system paths.

## Verification Checklist
- [ ] Project root exists and directory layout matches standard conventions.
- [ ] Essential manifests exist (`README.md`, `.gitignore`, build descriptor).
- [ ] Smoke check or build command succeeds without errors.
