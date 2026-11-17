# UI Timeline Contract

## Goal
The live agent run must read strictly chronologically: newest at the bottom, zero stale or duplicated content, matching the behavior and UX guarantees of AndroidHarness.

## Invariant Specifications

### I1: Segmented Turn Model
- **Definition:** Every turn is modeled as a strictly ordered, append-only list of typed segments: `TurnSegment` (`Text` | `Tool` | `FileOp` | `Status`).
- **Stable Identity:** Each segment possesses a deterministic, unique, and stable `segmentId`. A segment's id remains constant whether it is actively streaming or committed.
- **Testable Assertion:** For any turn $T$, $T.\text{segments}$ is an ordered sequence $[S_1, S_2, \dots, S_n]$ where each $S_i.\text{id}$ is distinct and immutable.

### I2: Arrival Order Preservation
- **Definition:** The display order in the UI list matches event arrival order exactly:
  $$\forall i < j,\quad \text{arrival}(S_i) \le \text{arrival}(S_j) \implies \text{indexInList}(S_i) < \text{indexInList}(S_j)$$
- **Testable Assertion:** No segment $S_k$ is ever inserted at a list index above an existing older segment $S_j$ ($j < k$). Specifically, live tool cards, file diff cards, and status rows must never be placed above prior streaming narration or older segments within the turn.

### I3: Live Segment is the Terminal Segment
- **Definition:** During execution, the currently live segment (e.g. streaming narration delta, active tool execution, or pending approval) is rendered as the **last** item of the turn.
- **No Displaced Widgets:** Live activity is not hosted in a detached header, floating card above narration, or out-of-order preview block.
- **Testable Assertion:** At every sampling timestamp $t$ while the turn is active, $\text{liveSegment}(t) == T.\text{segments}.\text{last}()$.

### I4: Downward Text Streaming & Top-Line Anchoring
- **Definition:** As streaming text grows in length, it expands strictly downward. Its first rendered line's screen coordinate $y_{\text{top}}$ remains stable ($\Delta y_{\text{top}} = 0$).
- **Testable Assertion:** For consecutive screen samples $t_a < t_b$ where segment $S$ receives additional tokens and the user has not manually scrolled:
  $$|y_{\text{top}}(S, t_b) - y_{\text{top}}(S, t_a)| \le 2\text{px}$$
  $$y_{\text{bottom}}(S, t_b) \ge y_{\text{bottom}}(S, t_a)$$

### I5: Post-Turn Cleanliness & Duplicate Suppression
- **Definition:** Once a turn concludes (or a new run resumes/retries):
  1. No stale "Stopped", "Paused", or in-progress chrome remains above newer content.
  2. Repeated narration sentences (e.g. identical introductory phrases re-emitted across retries or continuations) collapse into a single occurrence.
- **Testable Assertion:**
  - Count of "Stopped" chips or stale action rows above the latest turn == 0.
  - Count of identical normalized sentences ($\text{norm}(s)$) within the turn/continuation window == 1.

### I6: Viewport Follow & Follow-Pause On Upward Scroll
- **Definition:** While auto-following is active, the bottom edge of the newest segment is kept within $24\text{dp}$ of the visible list bottom.
  $$\text{viewportBottom} - y_{\text{bottom}}(S_{\text{newest}}) \le 24\text{dp}$$
- **Scroll Break:** When the user initiates an upward drag/scroll gesture, auto-following immediately disengages. New segments continue to append below without violently snatching the viewport away from the user.
- **Testable Assertion:** During uninterrupted follow, $\ge 95\%$ of sample frames satisfy distance $\le 24\text{dp}$. Upon upward scroll, follow state becomes `false` and viewport offset does not jump to bottom until user explicitly taps "Jump to latest".

---
*Contract version: 1.0.0*
