# Changelog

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
