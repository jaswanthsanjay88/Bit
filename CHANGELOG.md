# Changelog

## 2.2.2

Changes since `v2.2.1`.

### Memory v2 & Auto Dream
- Added structured file memory (`memory/global/` and `memory/projects/<id>/`) with `MEMORY.md` indexing, the `memory` tool, secret redaction, and automatic project memory updates after workspace edits.
- Added full-screen Memory Vault, Memory Editor, and Memory Import screens, plus background `MemoryDreamWorker` / `AutoDreamManager` memory consolidation.

### Agent Workspace, Git & GitHub Tools
- Upgraded in-app Git and GitHub workspace tooling (`GitRemoteTools`, `GitHubHarnessTools`, `WorkspaceGitRunner`, `JGitWorkspaceClient`) and tool exposure / approval policies.

### Curated Model Store & Integrity Verification
- Enabled remote catalog entries in `site/api/models.json` to override built-ins and hide deprecated entries (`removed: true`), with 24-hour TTL background cache refresh and non-blocking UI loading.
- Added optional `sha256` verification during `ModelDownloadService` downloads (deleting corrupted files on mismatch) and `license` display in `ModelDetailSheet`.
- Backfilled SHA-256 digests, exact byte sizes, and commit-pinned Hugging Face URLs across `site/api/models.json`, added PR validation CI (`model-store.yml`), and updated contributor documentation.

## 2.2.1

Changes since `v2.2.0`.

### Speech & Voice (Cactus Whistle)
- Integrated on-device Cactus Whistle STT (`16.9 MB`, 7 languages) via native JNI bindings for private, low-latency microphone dictation and Live Mode voice conversations.
- Added a Speech Engine selector (`Cactus Whistle` vs `Default STT`), language chips, thread count slider, keyword biasing, and inline download/delete controls in Voice Settings.
- Replaced legacy Whisper Tiny entries with Cactus Whistle across Model Store, downloads, onboarding, and setup flows.

### Rendering, Composer & Performance
- Replaced WebView KaTeX math rendering with a pure native Jetpack Compose math layout engine (`NativeMathRenderer`), eliminating scroll lag in long mathematical responses.
- Improved streaming parser handling for partial tokens and short numeric tokens, and removed redundant slash triggers inside the expanded composer.
- Updated SmolVLM and Cactus Whistle vector icons across Model Store and model pickers.

### Liquid Glass & Release Build
- Fixed `Liquid glass` disable/Material toggle behavior in Appearance Settings so glass effects and backdrop capture turn off cleanly across navigation chrome, composer pills, sheets, and toast banners.
- Renamed GitHub OAuth configuration secret mapping (`BIT_GITHUB_CLIENT_ID`) to avoid reserved secret prefixes in CI workflows.

## 2.2.0

Changes since `v2.2.0-beta.3`.

### Skills, Chat & Navigation
- Improved Agent Skill directory and file path resolution across workspace and app-private skill stores (`/skills`, `.agent/skills`, slug normalization, and reference files).
- Fixed duplicate thinking animations during active agent and reasoning runs.
- Enabled direct navigation to Workspace Files and Terminal from the top bar and drawer menus.
- Added a quick `/` command button to the composer toolbar and fixed pasted file paths or URLs falsely opening the slash command menu.

### Rich Math Rendering
- Bundled offline KaTeX rendering in an isolated local WebView for display equations, matrices, align blocks, and complex inline math expressions.

### Network Proxy, Privacy & Cost Usage
- Added persistent global HTTP/SOCKS5 proxy configuration with Keystore-encrypted optional credentials and bypass host/CIDR rules.
- Added Privacy & Security controls: biometric/PIN app lock with auto-lock timeout, screenshot blocking (`FLAG_SECURE`), hardened cloud backup exclusions, and an in-app Privacy Policy viewer.
- Updated model pricing rates and redesigned the Usage & Statistics screen with clear token, cache, and cost formula breakdowns.

## 2.2.0-beta.3

Changes since `v2.2.0-beta.2`.

### Build & Release
- Tracked stripped `arm64-v8a` `libbitnet_engine.so` and gated `:bitnet-kt` CMake builds on local `scratch/BitNet` availability so release CI builds without external artifacts.
- Added R8 `-dontwarn` rules for Eclipse JGit desktop JVM references and fixed `:bitnet-kt` consumer ProGuard keep rules (`com.bit.bitnet`).

## 2.2.0-beta.2

Changes since `v2.2.0-beta.1`.

### Live Mode & Chat Status
- Added Live Mode voice conversations with configurable model selection, access levels (`Talk`, `Read`, `Start Tasks`), silence timing, and handoff into background tasks.
- Added an inline live action status row directly under your prompt with debounced transitions, expandable completed steps, and automatic Retry recovery on stalls or errors.
- Refined Bit Bot states: dots-only Thinking wave, magnifying glass for local lookups, binoculars for web search, and a balanced Downloading arrow.

### Storage & Offline Controls
- Redesigned System Storage & Backups layout for clearer space breakdown and maintenance actions, plus offline-only web access controls.

### Build & Reliability
- Fixed unit-test working directory resolution for bundled skill assets on Linux CI runners.

## 2.2.0-beta.1

Changes since the last APK, `v2.1.9`.

### Onboarding
- New continuous onboarding: aurora stage, liquid-glass screens, saved progress, metered Wi-Fi gating, reduced-motion snaps, and a Done-to-chat handoff.

### Chat
- Linear run timeline replaces the old run cards, with a single live status line, clearer stop reasons, and less duplicate chrome.
- Composer and transcript touch targets, permission highlighting, and light/dark contrast updates.
- Reverse chat paging, a lighter composer scrim, and live dictation (online speech plus on-device partials).
- Offline mode is a local chatbot: tools, shell, skills, and network stay off.

### Agent
- Automations with schedules, a swipe-to-delete list, and no completion banner while the app is in front.
- Plan mode, ask-user that waits for an answer, and sub-agents with their own identity.
- Approval mode is kept across restarts. Turbo asks for biometric confirmation before it turns on.
- Tool schemas are sanitized for Gemini, Anthropic, and OpenAI-compatible APIs, with free-model failover when a call fails.
- Context estimate and per-turn cost. Local and free models stay at $0.

### Memory, settings, and home
- Memory vault groups facts and normalizes them into one fact per slot.
- Apple-style settings, haptics, Learn BIT lessons, and a simpler empty chat with Donate and Discord.
- Avatar keeps the color you pick. Thinking turns the body, not a separate eye.
- Android 16 promoted ongoing notification for the live agent, with short status text and approve or deny when waiting.

### This beta
- Settings no longer shows Miscellaneous (Typed / Whisper Flow).
