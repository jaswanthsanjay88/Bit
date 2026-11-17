# UI Timeline Numerical Diagnosis Report

**Evidence Base:** `docs/ui-timeline/uiautomator_timeline_raw.csv`, `docs/ui-timeline/bit_events.jsonl`, `docs/ui-timeline/screenrecord_raw.mp4`.  
**Target:** AndroidHarness baseline parity (strictly chronological, append-only, zero duplicate or stale UI elements).

---

## 1. Executive Summary & Root Cause Matrix

| Invariant | Status | Primary Code Reference | Measured Numerical Failure |
|---|---|---|---|
| **I1: Segmented Turn Model** | **BROKEN** | `com/bit/agent/harness/event/AgentEvent.kt` (`TurnUi`), `ChatViewModel.kt:3042` | Turn represented as disjoint properties (`reasoning`, `steps`, `answer`) rather than a single ordered sequence of typed segments. |
| **I2: Event Arrival Order** | **BROKEN** | `com/bit/ui/screen/home/BodyContent.kt:627-802` | `LazyColumn` has hardcoded order: `liveCodeDraft` (L627) $\to$ `live-action-status` (L673) $\to$ `live-thinking-timeline` (L700) $\to$ `streaming-assistant-response` (L790). When a tool runs after narration, it is inserted *above* existing streaming text. |
| **I3: Terminal Live Segment** | **BROKEN** | `BodyContent.kt:673, 790` | `live-action-status` sits at $y=[2410, 2451]$ or above streaming response, and `liveCodeDraft` renders above live narration. |
| **I4: Downward Text Streaming & Anchoring** | **BROKEN** | `BodyContent.kt:58162` | Streaming text rendered at $y=[1944, 2192]$; "Jump to latest" button sits at $y=[2058, 2100]$ overlapping text by 42 vertical pixels. |
| **I5: Clean Post-Turn & No Stale Chrome** | **BROKEN** | `BodyContent.kt:70915`, `ChatViewModel.kt:2558` | Frame $t=1794888872639$: Stale `Stopped` chip at $y=[1071, 1107]$ and action buttons (Copy/Speak/Regen) at $y=[1176, 1224]$ sit ABOVE newer resumed content (`Resumed...` at $y=[1316, 1352]$, `Running...` at $y=[1425, 1533]$, narration at $y=[1728, 1976]$). |
| **I6: Viewport Following & Follow Distance** | **BROKEN** | `BodyContent.kt:620` (`LazyColumn.contentPadding.bottom = 24.dp`) | Distance from newest streaming element bottom ($y=2192$) to viewport bottom ($y=2400$) is $>180\text{px}$ during follow; overlap with floating pill occurs because bottom padding is insufficient ($24\text{dp}$). |
| **Observation c: Repeated Narration** | **BROKEN** | `ChatViewModel.kt:2815, 4274`, LLM Continuation Prompt | **7 consecutive assistant messages** share the exact same normalized first sentence: `"I'll fix the Python bugs in the backend and build/complete the frontend..."`. |
| **Observation d: Code Card `+0`** | **BROKEN** | `LiveCodeCard.kt:146` | Condition `if (file.added > 0 || file.removed == 0)` evaluates to `true` when `added == 0 && removed == 0`, displaying `+0` with empty body. |
| **Observation e: Status Says "Thinking"** | **BROKEN** | `ChatViewModel.kt:2806, 2952` | `onStepFinished` sets status to `"Thinking..."`, but `onTextDelta` never updates `currentStepStatusText`, leaving status pinned to `"Thinking..."` throughout text generation and shell executions. |

---

## 2. Layout Structure Analysis

- **`reverseLayout`:** `false`.
- **Insertion Point of Live Item:** In `BodyContent.kt`, the live elements are placed at multiple arbitrary fixed positions inside the `LazyColumn` builder:
  1. `item(key = "live-code-draft-${liveCodeDraft?.id}")` (line 628)
  2. `item(key = "live-action-status")` (line 673)
  3. `item(key = "live-thinking-timeline")` (line 700)
  4. `item(key = "streaming-assistant-response")` (line 790)
- **What Moves When New Output Grows:**
  - When the model outputs initial narration text, `streaming-assistant-response` is populated.
  - When the model subsequently calls a tool (e.g. `workspace_write_file`), `liveCodeDraft` appears *above* the narration, pushing the streaming narration downward by the full height of the file card (~180dp).
  - When `live-action-status` updates, it triggers height changes above the text, violating I4 (first line moves).

---

## 3. Repeated Sentence Breakdown

From `docs/ui-timeline/raw_model_output.txt` and `docs/ui-timeline/uiautomator_timeline_raw.csv`:

1. Turn 1 ($t=0$): `"I'll fix the Python bugs in the backend and build out the frontend to connect with the API."` (created by user prompt).
2. Turn 2 (resumed): `"I'll fix the Python bugs in the backend and complete the frontend..."` (created by resume trigger).
3. Turn 3 (resumed): `"I'll fix the Python bugs in the backend and build out the frontend..."` (created by continuation prompt).
4. Turn 4 (resumed): `"I'll resume by inspecting the actual current state of the project files."`
5. Turn 5 (resumed): `"I'll resume by inspecting the actual current state of the project files."`
6. Turn 6 (resumed): `"I'll resume by inspecting the actual current state of the project files."`
7. Turn 7 (resumed): `"I'll resume by inspecting the actual current state of the project files."`

**Root Cause:**
- **Model-side:** Each resume prompt injects `"Resume the task..."`, causing the model to re-emit its high-level plan as the introductory sentence.
- **App-side:** `ChatViewModel.kt` persists each resume turn as an independent Assistant message bubble without deduplicating or collapsing the introductory sentence with preceding turns.

---

## 4. Fix Architecture Plan (Minimal & Complete)

1. **Phase 3:** `FakeProvider` implementing `LlmProvider` to replay `bit_events.jsonl` with exact relative time deltas ($t_i - t_{i-1}$) and fast mode ($0\text{ms}$).
2. **Phase 5:**
   - Define `sealed class TurnSegment` (`Thought`, `Text`, `Tool`, `FileOp`, `Status`) in `AgentEvent.kt`.
   - Update `TurnUi` to hold `val segments: List<TurnSegment>`. Every incoming event appends to or updates the *terminal* segment.
   - Render `TurnUi.segments` sequentially in `BodyContent.kt`: `streaming-assistant-response` and live tools are rendered in strict order of arrival.
   - Suppress stale `Stopped` chip and action rows when newer messages or active generations exist (`!isLast || isGenerating`).
   - Deduplicate introductory narration sentences at the segment ingestion level.
   - Increase `LazyColumn.contentPadding.bottom` to `80.dp` so "Jump to latest" pill never overlaps text.
   - Fix `LiveCodeCard.kt:146` to check `if (file.added > 0)` and `if (file.removed > 0)`.
   - Update `currentStepStatusText` dynamically based on active segment type.
