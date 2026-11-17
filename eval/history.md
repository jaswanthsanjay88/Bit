# Historical UI Timeline Defects & Mutation Verification Matrix

This ledger catalogs historical UI timeline defects, the architectural fixes applied in `feature/ui-timeline-port`, and the exact test assertions that fail if any fix is reverted or mutated.

---

## Defect 1: Stale "Stopped" Chip and Footer Chrome on Resumed Turns
- **Symptom:** Invariant I5 violation. Frame $t=1794888872639$: A "Stopped" chip and message action row (Copy, Speak, Regenerate) remained visible in the middle of a resumed turn, above newer live activity.
- **Root Cause:** `BodyContent.kt` previously evaluated `if (!isGenerating || !isLast)` for footer actions, causing all non-last messages in history to render tail actions even after resumption.
- **Fix:** In `BodyContent.kt:1425`, gated tail chrome strictly behind `val showTailChrome = isLast && !isGenerating`.
- **Mutation Reversion:** Revert condition to `showTailChrome = !isGenerating`.
- **Target Test:** `TurnLifecycleStateMachineTest > testZeroStaleStoppedChipsOrFooterOnNonTailMessages`.
- **Mutation Verification:** Test asserts that among 5 historical messages, only message 5 has `showTailChrome == true`. With mutation, test fails with `expected:<1> but was:<5>`.

---

## Defect 2: Repeated Introductory Narration on Resume / Continuation
- **Symptom:** Invariant I5 violation. The same introductory sentence (*"I'll fix the Python bugs in the backend and build/complete the frontend..."*) repeated 7+ times across consecutive assistant messages.
- **Root Cause:** Resume prompt invited plan restatement; engine appended each resume turn without commentary deduplication.
- **Fix:** Implemented `NarrationDeduplicator.kt` with $\ge 5$ word gate, token overlap $\ge 0.90$, partial sentence holdback, and fixed prompt template in `ChatViewModel.kt`.
- **Mutation Reversion:** Bypass deduplicator (`val deduped = rawNarration`) or reduce word gate to 0.
- **Target Test:** `TurnUiPropertyTest > testInvariantI5_NarrationDeduplication` & `NarrationDeduplicatorTest > testConsecutiveContinuationIntroRepeated`.
- **Mutation Verification:** Tests assert repeated intro is suppressed while legitimate similar items are preserved. Bypass causes assertion failure on output length and duplicate count.

---

## Defect 3: Displaced Live Widgets Above Streaming Narration
- **Symptom:** Invariants I2 & I3 violation. `liveCodeDraft` and `live-action-status` rendered *above* streaming narration.
- **Root Cause:** `LazyColumn` had hardcoded slot order (`liveCodeDraft` $\to$ `live-action-status` $\to$ `live-thinking-timeline` $\to$ `streaming-assistant-response`).
- **Fix:** Unified `TurnSegment` list (`Thought`, `Commentary`, `Tool`, `FileOp`, `Status`) rendered in strict arrival order; terminal segment is live.
- **Mutation Reversion:** Prepend tool segments to head of `segments` list: `segments = listOf(newSeg) + segments`.
- **Target Test:** `TurnUiPropertyTest > testInvariantI2_DisplayOrderMatchesArrivalOrder` and `testInvariantI3_LiveSegmentIsLastSegment`.
- **Mutation Verification:** Tests assert monotonically increasing timestamps and `segments.last().isLive == true`. Prepending causes `AssertionError: Display order must match event arrival order`.

---

## Defect 4: "Jump to Latest" Button Overlaps Text & File Card Shows "+0"
- **Symptom:** Invariant I4 / I6 violation. Floating jump button hovered directly over lowest text lines (42px vertical overlap); file card showed "+0" with an empty body.
- **Root Cause:** `LazyColumn` bottom content padding was fixed at `80.dp` regardless of jump button visibility; `TurnEditedFilesCard` rendered `+0` when `added == 0 && removed == 0`.
- **Fix:** Added `onSizeChanged` on jump button to dynamically expand `LazyColumn.contentPadding.bottom` by `jumpButtonHeightDp + 16.dp`; updated `TurnEditedFilesCard` to render `"New"` badge.
- **Mutation Reversion:** Remove dynamic padding expansion (`bottom = 80.dp`).
- **Target Test:** `TurnScrollAndFollowTest > testJumpButtonClearanceEliminatesTextOverlap`.
- **Mutation Verification:** Test asserts padding expands to $\ge 136\text{dp}$ when `userScrolledUp == true`. Reversion causes `expected:<136> but was:<80>`.

---

## Defect 5: Status Pinned to "Thinking..." During Tool Run and Narration
- **Symptom:** Invariant I1 / status violation. Status indicator remained stuck on `"Thinking..."` while text was streaming or bash commands were running.
- **Root Cause:** `currentStepStatusText` was only updated on tool finish, not on text deltas or tool committed events.
- **Fix:** In `TurnUi.currentStatusLabel()`, dynamically derived active label from terminal segment type (`Writing <file>…`, `Editing <file>…`, `Waiting for approval…`, `Generating answer…`).
- **Mutation Reversion:** Hardcode `currentStatusLabel()` to return `"Thinking…"`.
- **Target Test:** `TurnLifecycleStateMachineTest > testStatusDerivesFromActiveSegmentType`.
- **Mutation Verification:** Test asserts transitions through Thinking $\to$ Searching $\to$ Editing $\to$ Writing $\to$ Answering $\to$ Done. Reversion fails on step 2 with `expected:<Searching the web> but was:<Thinking…>`.
