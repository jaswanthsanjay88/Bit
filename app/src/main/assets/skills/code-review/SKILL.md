---
name: code-review
description: Audit code for memory safety, immutability, security vulnerabilities, and adherence to clean architecture.
category: quality
---

# Code Review & Quality Assurance Guide

## When to Use
- Reviewing Git diffs, staged commits, or pull requests before merging.
- Auditing code changes for architectural violations, thread safety bugs, or memory leaks.
- Enforcing security best practices: input validation, SQL injection prevention, safe file path resolution, and no hardcoded secrets.
- Verifying code quality requirements: immutability, small functions (<50 lines), and 80%+ test coverage.

## When NOT to Use
- Formatting-only checks that can be handled automatically by linters / spotless / ktlint.
- Rewriting code wholesale when an advisory note or small patch is sufficient.

## Step-by-Step Procedure
1. **Diff Examination**:
   - Inspect changes using `git_diff` or reading modified files via `read_file`.
   - Identify touched modules, classes, and public interfaces.
2. **Quality Checklist Audit**:
   - **Immutability**: Check that data models are immutable (`data class` with `val`, immutable collections).
   - **Security**: Verify input boundaries, parameterized queries, path traversal guards (`File(root, path).canonicalPath.startsWith(...)`).
   - **Architecture**: Enforce clean layer separation (UI does not touch database/network directly).
   - **Error Handling**: Verify exceptions are caught and surfaced safely; no silent swallows.
3. **Categorize Findings**:
   - Classify findings into **CRITICAL** (must fix before shipping), **WARNING** (potential risk), and **SUGGESTION** (readability/idiom).
4. **Actionable Remediation**:
   - Provide concrete replacement snippets for each finding.

## Exact Commands for this Environment
- Tools to use:
  - `git_diff`: Inspect current uncommitted or branch diffs.
  - `read_file`: Read full context of modified files.
  - `grep`: Check for banned patterns, hardcoded secrets, or deprecated API calls.
- Approval implications:
  - Code review is an analysis operation using read-only tools and runs without approval prompts.

## Common Failure Modes & Fixes
- **Missing Context**: Always inspect surrounding code (not just isolated diff lines) to understand state flow.
- **Nitpicking Style**: Focus on correctness, race conditions, edge cases, and security over subjective formatting preference.

## Verification Checklist
- [ ] No hardcoded secrets, tokens, or insecure API URLs found.
- [ ] All inputs validated at system boundaries.
- [ ] Immutability preserved across modified models.
- [ ] Unit tests present and passing for newly introduced logic.
