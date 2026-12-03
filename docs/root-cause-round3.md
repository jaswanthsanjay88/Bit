# Root-Cause Investigation Report — Round 3

This document records the concrete root causes identified before fixing each P0 and P1 bug in BIT, along with the code-level fix and unit-test verification.

---

## 1. P0-1 — `ask_user` returned `skipped` instead of asking the user

### Root Causes Found
1. **Tool filtering & exposure (`ToolExposurePolicy`, `CapabilityIntentRouter.filterTools`)**: Keyword/category filtering and tool-access policies could prune core interactive and memory tools (`ask_user`, `spawn_subagent`, `create_plan`, `remember`/`recall`/memory file tools) depending on prompt category.
2. **Non-interactive fallback & auto-skip timeout (`AgentLoop`, `SharedToolExecutor`)**:
   - `AgentLoop` enforced a timeout on the question gate and converted missing/timed-out UI responses into auto-skipped JSON (`skipped: true`), resolving the tool automatically instead of pausing.
   - Generic Q&A / boilerplate checks in `AgentLoop` rejected `ask_user` too aggressively on design/build prompts, and option-only prompts lacked a unified free-text input alongside selectable choices.
   - Closing the docked question panel or switching chats dropped or left no visible reopen trigger instead of keeping a `"Question waiting"` entry pinned in the active chat.
3. **Provider prompt consistency**: Non-default providers (including NVIDIA NIM and OpenAI-compatible endpoints) needed explicit instructions describing `ask_user` and when to ask clarifying questions vs answer directly.

### Fixes Applied
- Added `ToolExposurePolicy.ALWAYS_EXPOSED_CORE_NAMES` and enforced it across `CapabilityIntentRouter.filterTools` and `AgentLoop` (`ToolAccessMode.AUTO`, `ON_DEMAND`, `ALWAYS_AVAILABLE`).
- Removed timeout-based auto-skipping on `ask_user`; only an explicit **Skip** tap sends `skipped: true` with default answers.
- Added free-text input support alongside options in `AskUserTool` / `AskUserDockedPanel`, per-chat question persistence in `ChatManager` / `UmsChatRepository` / `ChatSessionRegistry`, and a clickable `"Question waiting"` row when the panel is dismissed without answering.
- Verified with `Round3HarnessPolicyTest` and `AgentLoopAndGuardTest`.

---

## 2. P0-2 — Plan mode executed writes and shell commands instead of producing a plan

### Root Causes Found
1. **Prompt-only enforcement**: Plan mode previously relied primarily on system prompt text (`"plan before coding"`), without an enforced per-run `RunMode { Plan, Build }` passed into the tool executor.
2. **Missing terminal plan tool**: There was no `create_plan` tool that persisted the structured plan (`PlanPage`) and cleanly halted the agent loop in `PlanReady` status.
3. **No write denial feedback loop**: Write/edit/shell/browser-mutation calls inside a Plan run were not systematically blocked at execution time or followed up with a Plan-mode correction nudge.

### Fixes Applied
- Propagated `RunMode { Plan, Build }` per chat through `ChatViewModel`, `AgentLoop`, `AgentHarnessEngine`, and `SharedToolExecutor`.
- Enforced Plan mode read-only policy in `SharedToolExecutor` and `AgentLoop`: allows read/list/search/web search/memory reads/`ask_user`/`create_plan`/read-only MCP tools; denies mutations (`write_file`, `edit_file`, `delete`, `shell`, package installs, non-read-only MCP, interactive browser actions) with `"Not available in Plan mode. Produce the plan."` plus a Plan-mode nudge on the next turn.
- Added `CreatePlanTool` (`create_plan`) that records the plan in session storage, terminates the run in `PlanReady`, renders the `"Created plan <title>"` + **Plan Ready** card with **Build** and **Revise** actions, and verified with `Round3HarnessPolicyTest`.

---

## 3. P0-3 — Sub-agents failed to deploy and lacked persistent visual identity

### Root Causes Found
1. **Tool filtering & bus routing**: `spawn_subagent` could be dropped by intent filtering; child sessions needed strict `(chatId, runId, subagentId)` routing, depth-1 enforcement, max-3 concurrency cap, and inheritance of parent Plan/permission denials.
2. **Missing deterministic visual identity**: Child sub-agents did not carry model-selected `shape` (`Round | Squircle | Heart | Cloud`) and `color` palette keys, nor deterministic conflict/parent-color fallback persisted across reopen.

### Fixes Applied
- Added `spawn_subagent` to `ALWAYS_EXPOSED_CORE_NAMES`, updated `SubagentTools`, `SubagentRunner`, `SubagentSessionBus`, and `PromptPipeline` with parent denial inheritance, depth 1, max 3 concurrent children, deterministic fallback hashing (`name + index`) on missing/conflicting identities, Waiting avatar state on the delegating parent, and 24 dp child avatar rows in `RunStream.kt`.
- Verified with `Round3HarnessPolicyTest`.

---

## 4. P0-4 — Chat opening scrolled from top to bottom and lagged on long histories

### Root Causes Found
1. **Top-anchored list + animated scroll-to-bottom**: `BodyContent.kt`'s `LazyColumn` started at index 0 = top (oldest message) and relied on scroll effects to jump to the bottom after measuring the list, causing visible scroll animation and layout work over full message histories on open.
2. **Full history loading & unthrottled auto-follow**: All messages rendered eagerly without keyset paging, and streaming scrolled unconditionally even after the user scrolled up.

### Fixes Applied
- Converted `BodyContent.kt`'s message `LazyColumn` to `reverseLayout = true` (first frame anchored at the latest message, zero open animation), keyset pagination loading pages of 30 messages on upward scroll with a top loading skeleton and stable keys, non-animated `scrollToItem(0)` follow only when near the bottom, and sidebar touch-down pre-warm.

---

## 5. P1-5 — Automations contrast failure on dark/glass cards and sidebar drawer items

### Root Causes Found
1. **Material 3 `contentColorFor(Color.copy(alpha = ...))` black fallback**:
   - In `HomeDrawerScreen.kt` (`AutomationDrawerCard`) and translucent surfaces, passing `color = scheme.surfaceVariant.copy(alpha = 0.4f)` to Material 3 `Surface(...)` caused `contentColorFor(...)` not to match any discrete theme surface token. Material 3's default fallback for unknown colors is `Color.Black`, turning card text/icons dark-on-dark (`contrast ratio < 4.5:1`) in Dark and AMOLED themes.
   - In `AutomationsScreen.kt`, `AppleGroupedCard` under `DesignStyle.LIQUID_GLASS` did not pass an explicit `tint = scheme.surfaceContainerLow` or provide `LocalContentColor provides scheme.onSurface`.

### Fixes Applied
- Replaced semi-transparent `Surface` alpha fills and missing `LocalContentColor` providers in `AutomationsScreen.kt` (`AppleGroupedCard`, `runs` sheet, rows) and `HomeDrawerScreen.kt` (`AutomationDrawerCard` + standard sidebar `ChatListItem` for automation chats) with explicit `scheme.surfaceContainerLow` / `scheme.surfaceContainer` backgrounds and explicit `scheme.onSurface`, `scheme.onSurfaceVariant`, `scheme.primary`, and `scheme.error` foreground roles.
- Updated every automation execution to create a real sidebar/chat thread (`"<Name>, <MMM d>"`, `origin = "automation"`, linked `automationId` and plain schedule), focused `AutomationsScreen` purely on schedule management (tapping a row opens its latest run chat; `"Runs"` sheet lists earlier run chats), and added `AutomationContrastTest` asserting WCAG 2.1 `>= 4.5:1` contrast across all built-in Light, Dark, and AMOLED palettes.

---

## 6. Verification Run

- Command: `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain`
- Unit Test XML Summary (`app/build/test-results/testDebugUnitTest`): **780 tests, 0 failures, 0 errors, 0 skipped (120 test suites)**.
- Key test suites added/updated:
  - `Round3HarnessPolicyTest` (P0-1, P0-2, P0-3)
  - `AutomationContrastTest` (P1-5 Light/Dark/AMOLED WCAG `>= 4.5:1` verification)
  - `CapabilityIntentRouterTest`, `AmbiguityAndEmptyContextTest`, `AgentLoopAndGuardTest`, `AvatarShapeAndStateTest`
