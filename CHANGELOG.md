# Changelog

All notable changes in BIT since the last GitHub push (`origin/master` @ `377958d`) through `feature/ui-timeline-port` and the current working tree are documented below.

---

## [Unreleased] — New Branch (`feat/automation-harness-and-apple-ui`)

### 1. Scheduled Automations Engine & Chat AI Tools (Ported from AndroidHarness)
- **Occurrence-Safe WorkManager Execution & Persistence (`app/src/main/java/com/bit/automation/AutomationManager.kt`, `AutomationWorker.kt`, `AutomationModels.kt`, `AutomationRepository.kt`)**
  - Replaced fire-and-forget asynchronous repository updates in `save`, `runNow`, `pause`, `resumeSchedule`, `cancel`, and `delete` with synchronized UMS persistence so UI screens and chat agent tools observe immediate, consistent task state without races.
  - Wired BIT's real configured model, endpoint, and encrypted `ProviderKeyStore` credentials via `AppContainer.getModelRepository()`, `LlmProviderResolver`, and `ActiveModelSession` (eliminating hardcoded `FreeModelCatalog` fallback-only execution).
  - Passed complete `ProviderConfig`, bound workspace `projectDir`, `sessionId`, and `ApprovalMode.AUTO` into `AgentLoop` while enforcing `AutomationPermissionPolicy` tool firewall rules (`READ_ONLY`, `WORKSPACE_WRITE`, `WITH_SHELL`, web-fetch write lock, and unconditional deletion ban) dynamically inside `toolExecutor`.
  - Implemented the end-to-end **verification retry loop**: `checkCommand` executes via `ShellTool` inside the workspace root with `ShellSafetyPolicy` validation, retries up to 5 attempts feeding failure output into subsequent agent turns, and records terminal `PASSED` or `BLOCKED` status with full metrics.
  - Injected user prompt turns into `targetChatId` for scheduled chat messages (`isScheduledMessage`) and generated verified link attribution plus result notifications with direct deep-links into the execution chat.
- **Live Network Observer & Connection Guard (`app/src/main/java/com/bit/automation/AutomationNetwork.kt`)**
  - Ported AndroidHarness's `ConnectivityManager` default-network callback observer (`AutomationConnectionState`, `AutomationNetwork`) tracking `NET_CAPABILITY_INTERNET`, `NET_CAPABILITY_VALIDATED`, and `NET_CAPABILITY_NOT_METERED` across Wi-Fi, cellular, and VPN changes.
  - Added `connectionGuard` coroutine monitoring inside `AutomationWorker.doWork()` so active background tasks abort and reschedule (`Result.retry()`) when required connectivity is lost.
- **Natural-Language AI Automation Planner (`app/src/main/java/com/bit/automation/AutomationAiPlanner.kt`)**
  - Ported AndroidHarness's `AutomationAiPlanner` onto BIT's `ModelRepository`, `ProviderKeyStore`, and `LlmProvider.generateResponse` streaming API.
  - Converts natural-language requests into structured `AutomationAiReply.Draft` definitions (`MANUAL`, `ONCE`, `HOURLY`, `DAILY`, `WEEKLY`, time/date, `dayOfWeek`, optional `checkCommand`) or asks one concise follow-up question (`AutomationAiReply.Question`).
- **Chat AI Automation Tools & Intent Routing (`app/src/main/java/com/bit/agent/harness/tools/AutomationTools.kt`, `CapabilityIntentRouter.kt`, `PromptPipeline.kt`)**
  - Expanded `automation_create` to support `once`, `hourly`, `daily`, `weekly` (`day_of_week` 1–7), and `manual` schedules, `permission_level`, optional `check_command`, `unmetered_only`, and `run_immediately`.
  - Expanded `automation_list` to surface schedule descriptions, next run timestamps, active chat targeting, and `blockedReason` / last run summaries.
  - Expanded `automation_manage` to support `run` (`run_now`), `pause`, `resume`, `cancel`, and `delete` directly from chat.
  - Widened `CapabilityIntentRouter` scheduling intent detection (`weekly`, `monthly`, `tomorrow`, `tonight`, `morning`, `evening`, `night`, `cron`, `recurring`, `repeat`, time patterns) and kept `automation_create`, `automation_list`, and `automation_manage` available across `WEB_RESEARCH`, `SHELL`, and general chat categories.
  - Added Rule 13 in `PromptPipeline.STATIC_CORE_PROMPT` documenting automation scheduling and management tools.

### 2. Clean Minimal Apple / Mac Automations UI
- **Full UI Rewrite (`app/src/main/java/com/bit/ui/screen/automation/AutomationsScreen.kt`)**
  - Replaced cluttered setup error cards, preset carousels, and floating dropdown FABs with a clean Apple/Mac inset-grouped UI matching `MemoryVaultScreen`:
    - Scroll-collapsing `LargePageTitle("Automations")` paired with an opaque-on-scroll `BitHeaderRow`, `0.5.dp` hairline divider, global active toggle (`BitSwitch`), and circular `+` button (`FloatingGlassCircleButton`).
    - Quiet single-pill setup indicator opening an on-demand permissions sheet (`Notifications`, `Unrestricted Battery`, `Exact Alarms`) only when system permissions block background execution.
    - Apple segmented control (`Tasks` / `History`), `GlassSurface` / tonal `Surface` grouped rows with status dots, compact one-tap `Run now` trigger, and toggle switch.
    - Streamlined Apple `ModalBottomSheet` editor featuring inline **Draft with AI**, 5-mode segmented schedule control, native `DatePickerDialog` & `TimePickerDialog`, weekday pill selector, Wi-Fi constraint switch, and collapsible `Permissions & Verification Check` disclosure.
    - Exported compact `ScheduledMessageRow` pill banner for chat threads with active scheduled tasks.

### 3. Claude-Compatible Memory Vault & Mac Design
- **Hierarchical `MEMORY.md` Architecture (`app/src/main/java/com/bit/memory/`, `AiMemoryWriter.kt`, `MemoryPlugin.kt`)**
  - Added an always-loaded `MEMORY.md` entrypoint index alongside typed topic markdown files (`profile`, `preferences`, `areas`, `topics`, `people`, `sensitive`) with YAML frontmatter, `[stated]` user provenance tracking, sensitive-topic consent gating, reversible change history (`MemoryChangeRecord`), and ZIP backup/restore.
  - Added v2 memory agent tools (`memory_list`, `memory_read`, `memory_write`, `memory_str_replace`, `memory_append`, `memory_delete`) with automatic index maintenance.
- **Mac-Style Memory Screen Redesign (`app/src/main/java/com/bit/ui/screen/memory/MemoryVaultScreen.kt`, `MemoryVaultV2Panel.kt`)**
  - Resolved double-title crossfade overlap and scrolled text bleed using `rememberCollapseProgress`, `LargePageTitle`, opaque top bar scrim, and hairline divider.
  - Replaced overlapping bottom search bars with `InlineAppleSearchField` right under the header, added direct `MEMORY.md` preview/inspection, category filters, and formatted Markdown detail sheets.

### 4. Interactive Agent Harness, `ask_user` Gate, Tool Parsing & Workspace Tools
- **`ask_user` Gate Wiring (`app/src/main/java/com/bit/agent/loop/AgentLoop.kt`, `SharedToolExecutor.kt`, `AskUserTool.kt`, `AskUserDockedPanel.kt`, `ChatViewModel.kt`)**
  - Fixed `ask_user` skipped-question bug by wiring `questionGate` through `AgentLoop` creation in `ChatViewModel.createAgentLoop` and the local GGUF multi-turn loop, tightening boilerplate question filtering, and supporting option `recommended` defaults.
- **Tool Call Parsing, JSON Repair & Provider Resilience (`app/src/main/java/com/bit/api/toolparse/parsers/`, `app/src/main/java/com/bit/api/util/`)**
  - Fixed `FencedJsonParser` so non-tool ```json blocks in assistant replies are preserved verbatim instead of discarded.
  - Improved `CompositeToolParser`, `PythonicParser`, `JsonRepair`, `ToolCallRepair`, `CompatHistory`, `HistoryMessageRepairer`, and `ProviderRetryPolicy` across DeepSeek, Anthropic, OpenAI-compatible, Kilo, and OpenRouter providers.
- **Pure-JVM JGit, File Viewer & Ripgrep Search (`app/src/main/java/com/bit/workspace/`, `CodingTools.kt`, `FuzzyEdit.kt`, `WorkspaceTools.kt`, `BrowserTools.kt`, `SkillTools.kt`)**
  - Added `JGitWorkspaceClient`, `OpenTargetResolver`, `WorkspaceGitTab`, and `WorkspaceFileViewerSheet`.
  - Upgraded `FuzzyEdit`, `AtomicFileWriter`, `BitBrowserEngine` verification, `SkillFolderImporter` / `CommandTemplate` / `SlashCommandResolver`, and workspace search/file tooling.

### 5. BIT Avatar v2, Apple Customization, Liquid Glass & Material 3 Parity
- **BIT Vector Avatar System (`app/src/main/java/com/bit/ui/bitbot/`)**
  - Implemented exact 1024px-matched BIT logo face geometry (pill eye + sharp concave 4-point star) across morphable Bezier silhouettes (`Round`, `Squircle`, `Heart`, `Cloud`), `AvatarPalette` color presets + contrast-safe foreground calculation, `AvatarStateMapper`, and `CustomizableBitAvatar`.
  - Rebuilt Appearance & Agent customization screens (`AppearanceSettingsScreen`, `AppearanceAgentSection`, `CustomPaletteSheet`, scrollable settings layout fixes).
- **Unified Apple / Material Chrome (`app/src/main/java/com/bit/ui/components/`, `DesignTokens.kt`, `PageChrome.kt`, `GlassSurface.kt`, `CanvasBackdropLayer.kt`)**
  - Standardized `BitHeaderRow`, `LargePageTitle`, `FloatingGlassCircleButton`, `AppleSegmentedPill`, `AnimatedStrikeText`, `MarkdownText` (`IncrementalStreamingMarkdown`, `MarkdownPreprocessor`, `LatexImageTransformer`), `Learn` screens, `ModelStore` components, and `Search` UI cards.

### 6. Linear RunStream, Timeline Invariants & 20 Laws of UX (`origin/master` → `HEAD`)
Included from the unpushed commit sequence (`5d6252c` → `d6fb52b`) since `origin/master` (`377958d`):
- **Linear `RunStream` & `LiveActivityLine` (`d6fb52b`, `04b2ecf`, `379110f`, `de8faeb`, `3636603`)**: Replaced boxy tool noise with chromeless `RunStreamItem` rows (`Thinking`, `Intent`, `Action`, `ActionGroup`, `Edit`, `EditGroup`, `Plan`, `SubAgent`, `WebSearch`), live shimmer/crossfade activity lines, tail-only action chrome, distinct stop reasons (`Cancelled`, `Failed`), and composer queue/mode controls.
- **Chronological Timeline Invariants I1–I6 & Redaction (`14f67cc` → `a7989b2`, `808ef27`)**: Enforced monotonic run sequencing, agent event logging with secret redaction, streaming narration deduplicator, lossless two-way segment mapping, loop breaker, and coalesced scroll-follow with gesture pause + floating jump button.
- **20 Laws of UX Systematic Overhaul (`4f866c0` → `f9390a4`)**: Aligned Light/Dark/AMOLED/Dynamic semantic contrast across onboarding, settings, chat, and workspace screens; gated animations via `LocalBitMotionPolicy.reduceMotion`; enforced `48.dp` touch targets; fixed 200% font scaling & error card collapse; enabled 1-tap workspace switching and turn file-change sheets; added model intent-before-action prompt policy (`091a7ac`).
- **UMS Chat Kind Migration, Safety & Core Cards (`5d6252c`, `0990945`, `04b9574`)**: Migrated UMS chat kinds, introduced `ShellSafetyPolicy`, Claude Todo checklist card, and Turn Edited Files card.

### 7. Native Engine, Reminders, Notifications, Storage & Verification
- **Reminders, Alarms, Timers & Device Control (`app/src/main/java/com/bit/reminders/`, `ReminderTools.kt`, `AppControlTools.kt`, `CodeIntelligenceAndDeviceTools.kt`, `PkgTools.kt`)**: Added native reminders, alarms, countdown timers, device diagnostics (`DoctorTool`, `HttpAndLogcatTools`), code intelligence, package tools, and secret output redaction (`SecretRedactor`).
- **Interactive Learn Hub, Built-In Skills & Discovery (`app/src/main/assets/learn/`, `app/src/main/assets/skills/`, `ui/screen/learn/`, `plugins/discover/`, `health/`)**: Added interactive Learn screens & markdown lessons, expanded built-in engineering skill library, plugin discovery catalog, and device health utilities.
- **On-Device Inference & Background Services**: Added `bitnet-kt` module and native C++ inference bindings (`llama-kt/src/main/cpp/gguf_lib.cpp`), `ModelCapabilityProfile`, `StreamingFrameMetricsTracker`, `BitAgentService`, `AgentRuntimeCoordinator`, `NotificationHelper` / `NotificationChannels`, and `ums` / `workspace` repository hooks for automation & memory collections.
- **Verification & Evals**: Full JVM unit test suite (`773` tests across `118` suites passing — including `AutomationManagerTest`, `AutomationSchedulingAndExecutionTest`, `CapabilityIntentRouterTest`, `AskUserToolTest`, `MemoryVaultV2AcceptanceTest`, `JGitWorkspaceClientTest`, `OpenTargetResolverTest`, `StreamingAndEditToolTest`, `ToolResultPairingTest`, `ChatSessionIsolationTest`, `HeaderTypographyIsolationTest`, `StoreDesignSystemTest`, and `app/evals/`).
