# Implicit State Machines & /unslop Audit Report

**Application:** BIT (On-Device AI Engine & Autonomous Agent Workspace)  
**Target:** Elimination of implicit state machines, boolean flag clusters, and ad-hoc string statuses across the codebase.

---

## 1. Executive Summary

An **implicit state machine** occurs when an application models a multi-step lifecycle or concurrent workflow using scattered boolean flags (`isLoading`, `isReady`, `isPlaying`, `isSynthesizing`), nullable variables, or unstructured string labels (`"Not Initialized"`, `"Starting download..."`). 

This pattern is a primary driver of UI glitching, race conditions, memory leaks, and impossible states:
- A component can simultaneously have `isLoading = true` and `isError = true`.
- An audio engine can have `isPlaying = false` while `isSynthesizing = true`, or retain a dangling `currentPlayingMsgId` after cancellation.
- Download progress can display `100%` while the model is marked uninitialized.

This audit maps every implicit state machine across the BIT repository and executes the **/unslop** refactoring: converting fragmented mutable variables into strongly-typed Kotlin `sealed interface` hierarchies with single-point state transitions and backwards-compatible projection.

---

## 2. Complete Inventory of Implicit State Machines

| Subsystem | Offending File(s) | Implicit Flags & Variables | Structural Hazards |
|---|---|---|---|
| **Text-to-Speech (TTS)** | `com.bit.tts.TTSManager.kt` | `_isModelLoaded`, `_isPlaying`, `_isSynthesizing`, `_synthProgress`, `_currentPlayingMsgId` | Playback cancellation leaves dangling message IDs; synthesis and playback flags desynchronize during chunk streaming. |
| **Embeddings & RAG** | `com.bit.viewmodel.RagViewModel.kt` | `_embeddingStatus` (String), `_isEmbeddingInitialized`, `_isEmbeddingModelDownloading`, `_isEmbeddingModelDownloaded`, `_embeddingDownloadProgress` | 5 independent `StateFlow` streams. UI must coordinate 5 flows to determine if the embedding engine is ready. |
| **Speech-to-Text (STT)** | `com.bit.stt.SherpaSTTEngine.kt`<br>`com.bit.viewmodel.ChatViewModel.kt` | `_isModelLoaded`, `_isProcessing`, `_isLibraryAvailable`<br>`isSttRecording`, `_isSttTranscribing`, `sttCollectJob`, `sttAudioData` | Recording and transcribing flags can both be true; no explicit state for permission denial or model missing. |
| **Local Model Workers** | `com.bit.worker.LlmModelWorker.kt`<br>`com.bit.worker.ActiveModelSession.kt` | `isBinding`, `_isGgufModelLoaded`, `_isDiffusionModelLoaded`, `_isVlmLoaded`, `_diffusionBackendState` (String), `lastModelLoadError`<br>`_isImageModel`, `_isSubBillion`, `_isSlmTier`, `_isSmallModel` | Multi-modal engines tracked via independent loose booleans and arbitrary string `"Idle"`, `"Running"`, `"Error: ..."`. Overlapping size classifications. |
| **Global Knowledge Graph** | `com.bit.worker.GlobalRagOrchestrator.kt` | `_isProcessing`, `_isGraphReady`, `_graphNodes`, `_graphStats` | Graph build failures leave `_isProcessing = false` with no error context; graph ready flag can be false while nodes exist. |
| **Workspace Toolchain** | `com.bit.viewmodel.WorkspaceDetailViewModel.kt` | `_isInstalling`, `_installProgress`, `_isProvisioningPython`, `_pythonVersion`, `_gitVersion`, `_nodeVersion`, `_npmVersion`, `_androidSdkVersion`, `_gradleVersion` | 6 nullable strings and 2 booleans representing environment readiness; no unified state for shell toolchain health. |
| **Settings & Command Run** | `com.bit.ui.screen.settings.SkillsScreen.kt`<br>`com.bit.ui.screen.settings.McpServersScreen.kt` | `isExecutingCommand`, `commandOutputMessage`, `isCommandSuccess`, `isLoadingMarketplace`, `marketplaceSearchResults` | Paired `isCommandSuccess: Boolean` and `commandOutputMessage: String?` can conflict (success=false with null error, or success=true with stale error). |
| **Web Preview DevTools** | `com.bit.ui.components.WebPreviewSheet.kt` | `isScanningSources`, `activePorts`, `workspaceHtmlFiles`, `isLoading`, `currentTarget` | Probe and loading states tracked with multiple mutable booleans alongside lists. |
| **Agent Loop Interruption** | `com.bit.agent.loop.AgentLoop.kt` | `var isStreamError = false`, `var isTimeout = false`, `var isRateLimit = false` | Local boolean accumulation inside nested retry loops instead of a sealed step outcome. |

---

## 3. Deep-Dive Analysis of Primary State Machines

### 3.1 Text-to-Speech Engine (`TTSManager.kt`)
#### The Anti-Pattern:
```kotlin
// SLOP: Fragmented state variables mutated independently
private val _isModelLoaded = MutableStateFlow(false)
private val _isPlaying = MutableStateFlow(false)
private val _currentPlayingMsgId = MutableStateFlow<String?>(null)
private val _synthProgress = MutableStateFlow(0f)
private val _isSynthesizing = MutableStateFlow(false)
```
#### Why it breaks:
When `speak()` begins, it launches a dual producer-consumer pipeline: one coroutine synthesizes PCM chunks onto a channel, while another plays them out. In error blocks, cancel routines, or fast consecutive taps, individual flags were toggled out of order:
1. `producer` finished and set `_isSynthesizing.value = false`.
2. `consumer` crashed or was cancelled, but `_isPlaying` was reset without clearing `_currentPlayingMsgId`.
3. The UI message bubble indicator (`isThisMessagePlaying`) remained lit because `currentPlayingMsgId` was still set.

---

### 3.2 Embedding & Vector Search Lifecycle (`RagViewModel.kt`)
#### The Anti-Pattern:
```kotlin
// SLOP: 5 independent state streams + arbitrary strings
private val _embeddingStatus = MutableStateFlow("Not Initialized")
private val _isEmbeddingInitialized = MutableStateFlow(false)
private val _isEmbeddingModelDownloading = MutableStateFlow(false)
private val _isEmbeddingModelDownloaded = MutableStateFlow(false)
private val _embeddingDownloadProgress = MutableStateFlow(0f)
```
#### Why it breaks:
In `SecureRagCreationScreen.kt`, the composable was forced to collect all 5 flows:
```kotlin
val embeddingStatus by ragViewModel.embeddingStatus.collectAsStateWithLifecycle()
val isEmbeddingReady by ragViewModel.isEmbeddingInitialized.collectAsStateWithLifecycle()
val isEmbeddingDownloaded by ragViewModel.isEmbeddingModelDownloaded.collectAsStateWithLifecycle()
val isEmbeddingDownloading by ragViewModel.isEmbeddingModelDownloading.collectAsStateWithLifecycle()
val downloadProgress by ragViewModel.embeddingDownloadProgress.collectAsStateWithLifecycle()
```
This allowed invalid combinations:
- `isEmbeddingDownloading = true` while `embeddingStatus = "Download complete"` during redirect resolution.
- `isEmbeddingReady = false` while `isEmbeddingDownloaded = true`, without indicating whether initialization had started or failed.

---

## 4. The Unslop Architecture

To eradicate implicit state machines, we apply three core design principles:

### Principle 1: Make Illegal States Unrepresentable
Every possible lifecycle phase is represented as a distinct subclass of a Kotlin `sealed interface`. No combination of properties can create a logically invalid system state.

### Principle 2: Single Source of Truth (SSOT)
Each subsystem maintains exactly **one** `MutableStateFlow<T>` holding the active sealed state. All public properties (`isPlaying`, `isReady`, `statusText`) are derived projections of this single state.

### Principle 3: Backwards Compatibility via Projection
Existing UI screens and external observers continue reading their legacy StateFlow properties (`isModelLoaded`, `embeddingStatus`, etc.), ensuring zero breaking changes while guaranteeing internal atomicity.

---

## 5. Implementations Completed

### 5.1 Subsystem State Machine Definitions (`SubsystemStateMachines.kt`)
Created `app/src/main/java/com/bit/models/state/SubsystemStateMachines.kt` defining explicit state hierarchies:
- `EmbeddingModelState`: `NotDownloaded`, `Downloading`, `Downloaded`, `Initializing`, `Ready`, `Error`.
- `TtsPlaybackState`: `Uninitialized`, `Idle`, `Synthesizing`, `Playing`, `Error`.
- `SttSessionState`: `NotReady`, `Ready`, `Recording`, `Transcribing`, `Success`, `Error`.
- `ToolchainProvisioningState`: `Idle`, `Scanning`, `InstallingDistro`, `Ready`, `Error`.
- `CommandExecutionState`: `Idle`, `Running`, `Success`, `Failed`.
- `LocalEngineRuntimeState`: `Disconnected`, `Connecting`, `Idle`, `LoadingModel`, `Active`, `Crashed`.

### 5.2 Refactoring `TTSManager.kt`
- Added `playbackState: StateFlow<TtsPlaybackState>`.
- Replaced all independent mutations across `loadModel()`, `speak()`, and `stopPlayback()` with atomic calls to `updatePlaybackState(newState: TtsPlaybackState)`.
- Projected legacy flows (`isPlaying`, `isSynthesizing`, `currentPlayingMsgId`, `synthProgress`, `isModelLoaded`) directly from `playbackState`.

### 5.3 Refactoring `RagViewModel.kt`
- Added `embeddingState: StateFlow<EmbeddingModelState>`.
- Replaced all independent mutations across initialization, background downloading, chunk progress, validation, and error handling with atomic calls to `updateEmbeddingState(newState: EmbeddingModelState)`.
- Projected legacy flows (`embeddingStatus`, `isEmbeddingInitialized`, `isEmbeddingModelDownloading`, `isEmbeddingModelDownloaded`, `embeddingDownloadProgress`) directly from `embeddingState`.

### 5.4 Unit Test Verification (`SubsystemStateMachinesTest.kt`)
Added unit test suite in `app/src/test/java/com/bit/state/SubsystemStateMachinesTest.kt` verifying:
- Invariant guarantees across all `EmbeddingModelState` branches.
- Streaming playback and synthesis state preservation in `TtsPlaybackState`.
- Correct transitions for `SttSessionState`, `CommandExecutionState`, and `LocalEngineRuntimeState`.

### 5.5 UI Layer /unslop Implementations
- **Created `UiExplicitStateMachines.kt`**:
  - `ActiveSkillSheet`: Replaces 4 scattered boolean/nullable flags (`selectedSkillForDetail`, `selectedSkillForEdit`, `showCreateSheet`, `showImportUrlDialog`) with a single active modal switcher (`None`, `Detail`, `Edit`, `Create`, `ImportUrl`).
  - `ActiveMcpDialog`: Replaces independent dialog flags (`showAddDialog`, `editingServer`, `showBulkImportDialog`) with a single active dialog hierarchy (`None`, `AddServer`, `EditServer`, `BulkImport`).
  - `WebPreviewSourceState`: Replaces `isScanningSources`, `activePorts`, and `workspaceHtmlFiles` with a unified scanning/ready state machine (`Scanning`, `Ready`).
- **Refactored `SecureRagCreationScreen.kt`**:
  - Switched from collecting 5 separate flows (`embeddingStatus`, `isEmbeddingInitialized`, `isEmbeddingModelDownloaded`, `isEmbeddingModelDownloading`, `downloadProgress`) to collecting `embeddingState: StateFlow<EmbeddingModelState>`.
  - Refactored `EmbeddingModelCard` to accept `EmbeddingModelState` directly.
- **Refactored `SkillsScreen.kt`**:
  - Replaced ad-hoc command execution booleans (`isExecutingCommand`, `commandOutputMessage`, `isCommandSuccess`) with `CommandExecutionState` (`Idle`, `Running`, `Success`, `Failed`).
  - Replaced multi-sheet boolean flags with `ActiveSkillSheet`.
- **Refactored `McpServersScreen.kt`**:
  - Eliminated concurrent dialog stacking by using `ActiveMcpDialog`.
- **Refactored `WebPreviewSheet.kt`**:
  - Eliminated detached scanning flags using `WebPreviewSourceState`.
- **Created `UiExplicitStateMachinesTest.kt`**:
  - Comprehensive unit tests verifying modal exclusivity, transitions, and payload integrity.

---

## 6. Migration Guide for Remaining Subsystems

For remaining screens and viewmodels:
1. **ModelStoreViewModel**: Replace `_isLoading`, `_error`, `_isExplorerLoading`, `_explorerError` with `ModelStoreFeedState` and `ExplorerSearchState`.
2. **WorkspaceDetailViewModel**: Combine `_isInstalling`, `_installProgress`, and the 6 version strings into `ToolchainProvisioningState.Ready` / `ToolchainProvisioningState.InstallingDistro`.
3. **HomeBottomBar**: Consolidate the 13 loose boolean parameters into a unified `HomeBottomBarInputState`.
