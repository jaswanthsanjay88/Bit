# AndroidHarness UI & Architecture Flow vs BIT Specification

> Date: 2026-11-15  
> Git Branch: `ui-thinking-overhaul`  
> Reference: `E:\BIT\scratch\AndroidHarness` (read-only)  
> Target: `E:\BIT` (`com.bit.agent`)  
> Discovery: Verified via CodeGraph index and source inspection (no unverified symbols or guesses).

---

## PART A: HOW ANDROIDHARNESS IS ARRANGED

### 1. Screens and Navigation
- **Screen Catalog & Routes (`com.androidharness.app.ui.AppNav.kt`)**:
  - `chat?kind={kind}` (`AppNav.kt:703`): New conversation entry point. `kind` is `CODE` or `CHAT`.
  - `chat/{sessionId}?messageId={messageId}` (`AppNav.kt:708`): Active conversation screen (`ChatScreen.kt:294`).
  - `subagent/{sessionId}/{toolCallId}` (`AppNav.kt:715`): Subagent inspector deck (`SubagentScreen.kt`).
  - `terminal?session={session}&project={project}` (`AppNav.kt:722`): Terminal pane (`TerminalScreen.kt`).
  - `files?session={session}&project={project}` (`AppNav.kt:728`): Workspace file browser (`FilesScreen.kt`).
  - `changes/{sessionId}` (`AppNav.kt:734`): Cumulative git/diff changes screen (`ChangesScreen.kt`).
  - `viewer/{path}?line={line}&session={session}&project={project}` (`AppNav.kt:740`): File/code viewer (`WorkspaceEditorScreen.kt`).
  - `automation` (`AppNav.kt:747`): Background automation manager (`AutomationScreen.kt`).
  - `projects` (`AppNav.kt:751`): Project management catalog (`ProjectsScreen.kt`).
  - `project/{projectId}` (`AppNav.kt:754`): Project detail view (`ProjectOverview.kt`).
  - `project/{projectId}/memory` (`AppNav.kt:757`): Project memory viewer (`ProjectMemoryScreen.kt`).
  - `project/{projectId}/automation` (`AppNav.kt:760`): Project scoped automations.
  - `build-test?session={session}&project={project}` (`AppNav.kt:765`): Build & test dashboard (`BuildTestScreen.kt`).
  - `settings` (`AppNav.kt:775`): Main settings navigation (`SettingsScreen.kt`).
  - `skills` (`AppNav.kt:779`): Skills manager (`SkillsScreen.kt`).
  - `stats` (`AppNav.kt:782`): Usage & token statistics (`StatsScreen.kt`).
  - `providers` (`AppNav.kt:786`): LLM provider keys and configurations (`ProvidersScreen.kt`).
  - `setup` (`AppNav.kt:789`): Onboarding & environment setup (`SetupScreen.kt`).
- **Navigation Structure & Drawer (`AppNav.kt:426-527`)**:
  - Drawer (`ModalNavigationDrawer` + `ProjectNavigationSidebar.kt`): Contains session search, project switcher, section selector (Chat vs Code), workspace shortcuts (Terminal, Files, Git changes), pinned projects, archived projects.
  - Header (`MainHeader.kt:42`): Drawer hamburger button, current model selector chip, workspace indicator, subagent badge, overflow menu.
  - Overflow Menu (`MainHeader.kt:180-240`): Share conversation, export transcript, clear messages, view memory, session settings.
- **Back-Stack Behaviour**:
  - Main routes pop back to `chat/{sessionId}` or `chat?kind=CODE`. Deep-linked screens (terminal, files, settings) pop cleanly using `nav.popBackStack()`. Double-back on empty backstack exits the app or closes the navigation drawer if open (`rememberDrawerState`).

---

### 2. Chat Screen Layout (Top to Bottom)
Implemented in `com.androidharness.app.ui.chat.ChatScreen.kt`:
1. **Header (`MainHeader`)** (`ChatScreen.kt:380`, `MainHeader.kt:42`):
   - Reads: `state.conversation` (`ConversationConfig`), active model ID, subagent state.
2. **Message List (`LazyColumn`)** (`ChatScreen.kt:420-530`):
   - Reads: `state.messages` (`List<MessageEntity>`), `state.turnUi` (`TurnActivity`), streaming deltas, search hits.
   - Items: `TurnActivityCard`, `Bubbles` (user/assistant bubbles), `ToolCallCard`, `LiveCodeCard`, `ActionCard` (`ApprovalCard`, `PlanApprovalCard`), `QuestionCard`.
   - NOTE: In AndroidHarness, the task list is NOT a regular chat bubble; it is tracked through `TodoStore` and rendered in steering controls.
3. **Status Line / Progress (`TaskProgressCard`)** (`ChatScreen.kt:620`, `TaskControls.kt:28`):
   - Reads: `state.taskControl` (`TaskRecord`), `state.busy` (`Boolean`).
   - Shows active turn phase, token counters, elapsed time, and resume/pause controls if interrupted.
4. **Run Tips Host (`RunTipHost`)** (`ChatScreen.kt:625`, `RunTips.kt:35`):
   - Reads: `state.busy`, `settings.runTipsEnabled`. Contextual hints during active runs.
5. **Message Queue Card (`MessageQueueCard`)** (`ChatScreen.kt:632`, `TaskControls.kt:140`):
   - Reads: `state.taskControl.queue` (`List<QueuedMessage>`). Shows user messages queued mid-run to steer the active turn.
6. **Composer (`MessageComposer`)** (`ChatScreen.kt:640`, `MessageComposer.kt:120`):
   - Reads: `composerValue` (`TextFieldValue`), `state.conversation`, `settings.steeringMode`, `settings.approvalMode`.
   - Includes: Input box with auto-expanding height, `/btw` side-question action (`SideQuestionSheet.kt`), skills picker trigger (`SkillsPickerSheet.kt`), voice input (`VoiceInput.kt`), send/stop button.

---

### 3. Message Model & Data Classes
- **Chat Messages**: `com.androidharness.app.data.db.MessageEntity` (id, sessionId, role, content, turnId, timestamp, toolCallsJson, attachmentsJson).
- **Tool Calls**: `com.androidharness.app.agent.ToolCall` (id, name, argumentsJson, status, result, executionTimeMs).
- **Thoughts / Reasoning**: `com.androidharness.app.agent.ThinkingBlock` (content, durationMs, tokens, isStreaming).
- **File Ops / Live Code**: `com.androidharness.app.agent.FileOpEvent` (op: CREATE/WRITE/EDIT/DELETE/MOVE, path, language, addedLines, removedLines, diffContent).
- **Questions**: `com.androidharness.app.agent.QuestionRequest` (question, options, multiSelect, recommended, timeoutSeconds).
- **Approvals**: `com.androidharness.app.agent.ApprovalRequest` (call: ToolCall, riskLevel: LOW/MEDIUM/HIGH, description, grantKey).
- **Task List**: `com.androidharness.app.agent.TodoItem` (id, content, status: "pending" | "in_progress" | "completed") stored in `com.androidharness.app.agent.TodoStore.kt:25`.
- **Summaries**: `com.androidharness.app.agent.TurnSummary` (filesChanged, toolsExecuted, durationMs, tokensUsed).

---

### 4. Event Flow & State Machine
- **Trace: `write_file` & `shell`**:
  1. *Model Output*: Streamed chunks from SSE endpoint (`LlmClient.kt`).
  2. *Parser*: `StreamingToolParser` buffers XML tags (`<invoke name="write_file">` / `<invoke name="shell">`).
  3. *Tool Executor*: `ToolExecutor.kt` routes call to `WriteFileTool` (`MoreTools.kt`) or `ShellTool` (`ShellTool.kt:18`).
  4. *Safety & Approval*: `ShellPolicy.kt:11` verifies command/path. If policy requires approval, `ApprovalRequest` is posted to `AgentEngine`.
  5. *Event*: Emits `AgentEvent.ToolStarted`, `AgentEvent.FileModified`, `AgentEvent.ToolFinished`.
  6. *ViewModel/State*: `ChatViewModel.kt` handles events, updates `state.turnUi` and `state.taskControl`.
  7. *Composable*: `ToolCallCard.kt:45` displays animated status; `LiveCodeCard.kt:62` displays syntax-highlighted diffs.
- **Turn State Machine**:
  - `IDLE` -> User sends message -> `RUNNING`.
  - `RUNNING` -> Model requests tool needing confirmation -> `WAITING_FOR_APPROVAL` (emits `ApprovalRequest`).
  - `RUNNING` -> Model invokes `ask_user` -> `WAITING_FOR_ANSWER` (emits `QuestionRequest`).
  - `RUNNING` -> Explicit user Stop -> `CANCELLED` (writes `TaskRecord(status = "interrupted", reason = "Stopped by user")`).
  - `RUNNING` -> Model completes without pending tools -> `COMPLETED` (folds into `TurnSummary`).
  - `RUNNING` -> Unrecoverable failure -> `FAILED`.

---

### 5. Card Catalogue
- **File Write / Edit Card** (`LiveCodeCard.kt:62`):
  - States: `RUNNING` (animated progress + file name), `SAVED` (+N/-N line counts, syntax tokens, "Open file"), `FAILED` (error message).
  - Expand: Tapping header expands full visual unified diff (`VisualDiffViewer.kt`).
- **Shell Tool Card** (`ToolCallCard.kt:45`):
  - States: `RUNNING` (spinner + executed command snippet), `SUCCESS` (terminal output preview), `FAILED` (stderr exit code).
  - Expand: Tapping reveals full scrollable output in monospace box.
- **Thought / Reasoning Card** (`ThinkingBlock.kt:35`):
  - States: `STREAMING` (pulsing indicator + thinking elapsed sec), `DONE` (duration + tokens summary pill).
  - Expand: Collapsed by default; tap expands full CoT trace.
- **Skill Loaded Card** (`ToolCallCard.kt:85`):
  - Displays skill icon, loaded name, category pill, and brief procedure preview.
- **Ask-User Card** (`QuestionCard.kt:40`):
  - Displays question, options as selectable radio/chips (or checkboxes if multi_select=true), "Recommended" badge on recommended choice, free-form text input, 5-minute auto-continue countdown.
- **Approval Card** (`ActionCards.kt:108`):
  - Action card with title, exact command/path inspected, "Deny", "Always", and "Allow" buttons.
- **Task List Floating UI** (`TaskControls.kt` & `TodoStore.kt`):
  - Tracks task progress across turn boundaries.

---

### 6. Live vs Finished Turn State
- **During Run (`Live`)**:
  - Live streaming assistant text (`MarkdownStreaming.kt`).
  - Unfolded tool steps with animated status rings (`ToolCallCard.kt`).
  - Active `TaskProgressCard` showing step number, tokens, and active tool.
  - Composer input converts to steering / queue mode (`MessageQueueCard.kt`).
- **Turn End (`Finished`)**:
  - Consecutive file modifications fold into a compact summary ("Created 4 files, edited 2 files").
  - Intermediate verbose tool steps collapse into `TurnActivityCard` header ("6 tools executed in 4.2s").
  - Final response text remains expanded.

---

### 7. Notifications & Background Run Management
- **Foreground Service**: `AgentService.kt:35` runs while any agent turn is executing (`NotificationCompat.Builder`).
- **Notification Actions**:
  - For `ApprovalRequest`: "Approve" / "Deny" action buttons directly in notification shade (`NotificationActionReceiver.kt`).
  - For `QuestionRequest`: Displays question; action to open chat.
  - For `RunComplete`: Tapping notification opens the exact `chat/{sessionId}` route via deep link `PendingIntent`.
- **Navigation Survival**: Runs are held in `AgentEngine` / `AgentService` application scope; navigating between screens or backgrounding the app never stops execution.

---

### 8. Visual System & Motion Spec (Code-Verified)
- **Colors (`app/src/main/java/com/androidharness/app/ui/theme/Color.kt`)**:
  - `LightColors` (`Color.kt:21`): Primary `#0B57D0` (Google Blue), PrimaryContainer `#D4E3FF`, Tertiary `#4A5560`, Surface `#FAFAFC`, SurfaceContainerHigh `#E7E9EF`.
  - `DarkColors` (`Color.kt:57`): Primary `#A8C7FA`, PrimaryContainer `#0B57D0`, Surface `#111318`, SurfaceContainerHigh `#272A30`.
  - `StatusColors` (`Color.kt:118`): `StatusLight` (Success `#157A3E`, Warning `#9A6A00`), `StatusDark` (Success `#83D69F`, Warning `#F0C97A`).
- **Corner Radii (`app/src/main/java/com/androidharness/app/ui/theme/Shape.kt:14`)**:
  - `HarnessShapes`: `extraSmall = 6.dp`, `small = 8.dp`, `medium = 12.dp`, `large = 16.dp`, `extraLarge = 24.dp`.
- **Typography (`app/src/main/java/com/androidharness/app/ui/theme/Type.kt:35`)**:
  - Font Families: `GoogleSans` (`R.font.google_sans_flex_variable`), `HarnessMono` (`R.font.noto_sans_mono_variable`).
  - Scale: Expressive typography with zero letter-spacing on headline/display, positive tracking on body/label, emphasized SemiBold weights.
- **Motion Parameters (`app/src/main/java/com/androidharness/app/ui/theme/Motion.kt`)**:
  - `defaultSpatialSpec`: `spring(dampingRatio = 0.86f, stiffness = 700f)` (`Motion.kt:21`).
  - `fastSpatialSpec`: `spring(dampingRatio = 0.9f, stiffness = 1100f)` (`Motion.kt:24`).
  - `slowSpatialSpec`: `spring(dampingRatio = 0.9f, stiffness = 380f)` (`Motion.kt:27`).
  - `defaultEffectsSpec`: `tween(durationMillis = 220, easing = FastOutSlowInEasing)` (`Motion.kt:30`).
  - `fastEffectsSpec`: `tween(durationMillis = 150, easing = FastOutSlowInEasing)` (`Motion.kt:33`).
  - `slowEffectsSpec`: `tween(durationMillis = 350, easing = FastOutSlowInEasing)` (`Motion.kt:36`).

---

### 9. Settings and Permission Modes
- **Storage**: `AppSettings.kt` backed by Jetpack DataStore preferences (`settings.preferences_pb`).
- **Permission Modes**:
  - `Ask each time` (`ApprovalMode.ASK_ALWAYS`): Every write/shell requires user confirmation.
  - `Confirm risky actions` (`ApprovalMode.CONFIRM_RISKY`): Read operations auto-pass; destructive edits/force push prompt.
  - `Full auto` (`ApprovalMode.FULL_AUTO`): All authorized workspace tools run without prompts.
  - Persisted per workspace/project in `com.androidharness.app.data.ProjectSettings`.

---

## PART B: HOW BIT DOES THE SAME THINGS TODAY

1. **Screens & Navigation**:
   - `MainActivity.kt:120`: Single `HomeScreen` with `ModalNavigationDrawer` (`HomeDrawerScreen.kt`). Other screens (`AutomationsScreen`, `SettingsScreen`) pushed via `ScreenRoute` sealed class.
2. **Chat Screen Layout**:
   - `HomeScreen.kt:110` -> `BodyContent.kt:210`. Contains `HomeTopAppBar`, `LazyColumn` for message items, `DynamicActionWindow`, and `HomeBottomBar`.
3. **Message Model**:
   - `com.bit.models.messages.Messages.kt:ChatMessage`, `ToolCallData`, `ReasoningTrace`.
4. **Event Flow**:
   - `AgentLoop.kt:141` -> `StreamingToolParser.kt:53` -> `SharedToolExecutor.kt:35` -> `AgentRunManager.kt:103` -> `ChatViewModel.kt:2880`.
5. **Card Catalogue**:
   - `ActivityBlock.kt:ActivityBlock` (tool steps), `LiveCodeCard.kt:LiveCodeCard` (file edits), `VisualDiffViewer.kt:VisualDiffViewer` (diff), `QuestionCard.kt:QuestionCard` (ask user), `ClaudeTodoCard.kt:ClaudeTodoCard` (todo list rendered inside message history item), `TaskProgressCard.kt:TaskProgressCard`.
6. **Live vs Finished**:
   - Turn status pill in top bar, live streaming assistant message, `TurnActivityCard` and `TurnEditedFilesCard` for finished summaries.
7. **Notifications & Background**:
   - `BitAgentService.kt:30` foreground service managed by `AgentRunManager.kt:151`. Action receivers in `AgentNotificationActionReceiver.kt`.
8. **Visual System**:
   - `Color.kt`, `Theme.kt`, `Type.kt`. Custom tokens in `Standards.kt`.
9. **Settings & Permission Modes**:
   - `AppSettingsDataStore.kt:87` (`APPROVAL_MODE`), `ApprovalMode.kt:6`.

---

## PART C: GAP TABLE

| Feature | AndroidHarness (Verified) | BIT (Verified or Missing) | Difference | Effort | Depends On |
|---|---|---|---|---|---|
| **Task List UI** | `TaskControls.kt:28`, `TodoStore.kt:25` | `ClaudeTodoCard.kt:58` (in `BodyContent.kt:1082`) | BIT renders todo card inline in chat LazyColumn; spec requires floating overlay above composer | M | TaskFloat composable |
| **DSML Parser** | `StreamingToolParser.kt:40` | `StreamingToolParser.kt:21` (Missing DSML spec) | BIT lacks `< \| DSML \| invoke>` with `<parameter string="true">` / `number="true"` | S | StreamingToolParser |
| **Interrupted Card Stale State** | `TaskControls.kt:90` | `AgentRunManager.kt:174`, `BodyContent.kt:881` | BIT leaves stale "interrupted" card on normal complete or new run | S | AgentRunManager / BodyContent |
| **Path Isolation in Shell** | `ShellPolicy.kt:393` | `ShellSafetyPolicy.kt:186` | BIT path guard fails on valid rootfs `/opt/android-sdk` container paths | S | ShellSafetyPolicy |
| **Turn End Fold** | `ConversationSections.kt:45` | `TurnActivityCard.kt:20` | BIT partially folds; lacks consecutive file op collapse grouping | M | TurnActivity |

---

## PART D: PROPOSED IMPLEMENTATION ORDER

### Phase 1: Reliability (Step A)
1. **DSML Tool Parser**:
   - Update `StreamingToolParser.kt` and `ToolCallRepair.kt` to handle `< | DSML | invoke name="...">` and `<parameter name="..." string="true">` / `number="true"` with `|` or `｜`.
   - Prevent premature turn completion while tool calls exist. Add chunk-split unit tests.
   - *PASS*: DeepSeek DSML tool execution unit tests pass 100%.
2. **Stale Interrupted Card Fix**:
   - In `AgentRunManager.kt` and `BodyContent.kt`, clear interrupted state upon starting a new run or finishing a complete turn. Only show on real user Stop.
   - *PASS*: Completing a turn never shows "Task interrupted".
3. **One Path World**:
   - Shell cwd strictly `/workspace`. Reconcile `/workspace` vs container paths in `ShellSafetyPolicy.kt`.
   - *PASS*: Host path `/data/data/...` rejected; container toolchains `/opt/android-sdk`, `/usr` permitted read-only.

### Phase 2: Task List Floating Overlay (`TaskFloat`)
1. Remove `ClaudeTodoCard` from `BodyContent.kt` message `LazyColumn`.
2. Implement stateless `TaskFloat.kt` in `app/src/main/java/com/bit/ui/components/TaskFloat.kt` with spring animation and ring progress.
3. Position in `HomeScreen.kt` / `BodyContent.kt` above composer (`imePadding`, bottom offset).
4. Connect to per-chat run state in `AgentRunManager` / `ChatViewModel`.
5. *PASS*: Asking for multi-step task shows floating pill above composer; scrolling chat does not move it; completes with 1.5s checkmark and slides down.
