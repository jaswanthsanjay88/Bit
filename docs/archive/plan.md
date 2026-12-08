# Performance Optimization & Stage Pipeline Plan

## Root Cause Analysis (Verified by Real Device PERF_TRACE Numbers)
1. Pre-request latency from `send_tapped` to `request_sent` was 71ms (well below 500ms target).
2. The 9s - 16s delay was caused by:
   - Upstream HTTP 429 rate limit on `inclusionai/ling-3.2-flash:free`.
   - Tool pipeline forcing all turns (including greetings like "heyyy") to attach 62 tool schemas and resolve to `inclusionai/ling-3.2-flash:free`.
   - ProviderRetryPolicy executing 6 retries with 5,000ms delay each (total 30s+ ceiling).
   - ChatViewModel `isGatedOutForTools` being hardcoded to `false` for API mode, preventing fast-path bypassing.
   - UI status getting stuck on "Thinking…" instead of showing real progression ("Working on it…" -> "Writing response…").
   - Old generation jobs not being cancelled when user queues a new message.

## Fix Implementation Steps
1. Fast-Path Bypass (`ChatViewModel.kt`, `HomeBottomBar.kt`):
   - Add `isGreetingOrChitChat(prompt)`.
   - Bypasses RAG pre-fetching in `HomeBottomBar.kt`.
   - Sets `hasTools = false`, `dagPlan = null`, and `ragContext = null` in `ChatViewModel.kt`.
   - Resolves to `kilo-auto/free` without tools (verified response latency: ~2.1s).
2. Model Resolution & Upstream Rate-Limit Guard (`FreeModelCatalog.kt`):
   - Exclude rate-limited upstream models (e.g., `ling-3.2`) when resolving tool models.
   - Fall back to verified fast tool-capable model (`nvidia/nemotron-3-ultra-550b-a55b:free`).
3. Retry Policy & Stage Timeout (`ProviderRetryPolicy.kt`, `BaseOpenAiProvider.kt`, `AgentLoop.kt`):
   - Cap retries at 3 with fast backoff (1s, 2s, 4s).
   - Enforce 30s maximum stage timeout; if no token/byte arrives in 30s, cancel job and surface Retry button.
4. Real Phase Transitions in UI (`ChatViewModel.kt`):
   - Transition to "Working on it…" immediately on `request_sent`.
   - Transition to "Writing response…" as soon as `first_token` arrives.
5. Stale Job Cancellation (`ChatViewModel.kt`):
   - In `sendChat`, if existing job is stale or awaiting first token, cancel it immediately before running the new turn.
6. Verify context header "1%" chip does not block sending.
7. Verification & Logcat Profiling:
   - Run unit test suite (`./gradlew testDebugUnitTest`).
   - Deploy APK to target phone (`1433631598120876`).
   - Profile "heyyy" turn on device with `PERF_TRACE` to verify total response time < 3s and pre-request latency < 500ms.
