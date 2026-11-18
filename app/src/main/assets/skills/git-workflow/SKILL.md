---
name: git-workflow
description: Branch, commit, diff, merge, and inspect git history with atomic commits and clean messages.
category: tools
---

# Git Workflow & Version Control Guide

## When to Use
- Checking working tree status (`git status`) and reviewing unstaged/staged diffs (`git diff`).
- Creating atomic conventional commits (`feat:`, `fix:`, `refactor:`, `test:`, `docs:`).
- Creating, switching, and merging branches (`git checkout -b <branch>`, `git merge`).
- Inspecting commit history and log graphs (`git log --oneline -n 10`).
- Resolving merge conflicts cleanly without dropping code.

## When NOT to Use
- Running force pushes (`git push --force`) or destructive rebases unless explicitly directed by the user.
- Committing temporary artifacts, build directories, IDE files, or credential secrets.

## Step-by-Step Procedure
1. **Status Inspection**:
   - Call `git_status` or run `git status -s` via `shell` to identify modified, added, and untracked files.
2. **Diff Review**:
   - Call `git_diff` to review exact hunk changes. Verify no unintended files or secrets are included.
3. **Staging & Conventional Commit**:
   - Stage relevant files with `git add <file>`.
   - Formulate commit message conforming to Conventional Commits:
     `<type>(<scope>): <short imperative description>`
   - Execute commit using `git_commit` or `git commit -m "..."`.
4. **Clean Verification**:
   - Check `git status` to verify working tree is clean for staged items.

## Exact Commands for this Environment
- Environment paths: PRoot repository root `/workspace`.
- Tools to use:
  - `git_status`, `git_diff`, `git_log`, `git_commit`: Native structured Git tools.
  - `shell`: For advanced git operations (branching, stash, log graph).
- Approval implications:
  - `git_status`, `git_diff`, `git_log` are non-destructive and execute without approval.
  - `git_commit`, `git branch -D`, `git reset` are mutating operations and require approval in `ASK_EVERY_TIME` mode.

## Common Failure Modes & Fixes
- **Merge Conflicts**: Use `git_diff` to locate conflict markers (`<<<<<<<`, `=======`, `>>>>>>>`). Edit conflicting files with `edit_file`, remove markers, and commit.
- **Detached HEAD**: Run `git checkout <branch_name>` or `git checkout -b <new_branch>` to re-attach.
- **Untracked Garbage**: Add build directories (`build/`, `.gradle/`, `node_modules/`) to `.gitignore`.

## Verification Checklist
- [ ] `git status -s` confirms working directory is in expected state.
- [ ] `git diff` shows only intended logical changes.
- [ ] `git log -n 1` shows the newly created atomic commit.
