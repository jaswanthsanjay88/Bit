---
name: debugging
description: Investigate root causes, analyze stack traces, inspect logcat, and construct regression tests.
category: tools
---

# Debugging & Root-Cause Analysis Guide

## When to Use
- Investigating application crashes, `NullPointerException`, `IndexOutOfBoundsException`, or UI freezes.
- Analyzing Android logcat logs (`adb logcat`), crash reports, and stack traces.
- Diagnosing failing unit tests, regression defects, and unexpected runtime states.
- Tracing data flow across ViewModel, Repository, Room database, and network layers.

## When NOT to Use
- Blindly guessing and applying random changes without reproducing the failure first.
- Modifying test assertions to hide failures rather than fixing underlying bugs.

## Step-by-Step Procedure
1. **Evidence & Stack Trace Capture**:
   - Collect exact exception type, message, and full stack trace from logcat or test runner output.
   - Note exact file path and line number of the origin call.
2. **File & Context Inspection**:
   - Open source file at failing line using `read_file` (viewing 20 lines before and after).
   - Check input parameters, nullability constraints, and state transitions leading to the line.
3. **Hypothesis Formulation**:
   - State concrete root-cause hypothesis (e.g. "Missing null check when parsing JSON field X").
4. **Reproduction Test**:
   - Locate existing test suite or write a minimal reproduction test in `src/test/`.
   - Run test to observe failure (RED).
5. **Surgical Fix & Verification**:
   - Apply minimal fix using `edit_file`.
   - Re-run test to confirm fix passes (GREEN).
   - Verify surrounding tests still pass.

## Exact Commands for this Environment
- Environment paths: Project source directory `/workspace/app/src/main/` and test directory `/workspace/app/src/test/`.
- Tools to use:
  - `read_file`: Inspect failing source code and test files.
  - `grep`: Search for error codes, method usages, or log tags across repository.
  - `edit_file`: Apply targeted fix.
  - `shell`: Run test task (e.g. `./gradlew testDebugUnitTest --tests "..."`).
- Approval implications:
  - Reading files and running grep are non-destructive and run immediately.
  - Editing files and executing test runs prompt for approval in `ASK_EVERY_TIME` mode.

## Common Failure Modes & Fixes
- **Unreproducible Flaky Test**: Check for non-deterministic time calls, unordered set iteration, or concurrency races.
- **Corrupted Cache/State**: Clear temporary files or run `./gradlew clean` if generated code is stale.
- **Hidden Root Cause**: Examine causal chain (`Caused by: ...`) rather than only top-level wrapper exception.

## Verification Checklist
- [ ] Root cause identified with concrete code reference (file and line).
- [ ] Reproduction test passes cleanly after fix.
- [ ] No regression in other tests in the module.
