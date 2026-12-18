# BIT

BIT is an agent that lives on your phone. Give it a task and it works through it step by step. Run models right on your device, or use your own API key for cloud models. It can use tools on your phone, and it has its own Linux space where it can write and run code.

<p align="center">
  <img src="docs/img/BIT_Banner.png" alt="BIT Android Offline AI Client" width="100%"/>
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.bit.agent">
    <img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" alt="Get it on Google Play" height="52"/>
  </a>
  &nbsp;
  <a href="https://buymeacoffee.com/jaswanthsanjay">
    <img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me A Coffee" height="44"/>
  </a>
</p>

<p align="center">
  <a href="https://bit.jaswanthsanjay.me"><img src="https://img.shields.io/badge/Website-bit.jaswanthsanjay.me-1F2937?style=flat-square" alt="Website"></a>
  <a href="https://github.com/jaswanthsanjay88/Bit/releases/latest"><img src="https://img.shields.io/github/v/release/jaswanthsanjay88/Bit?style=flat-square&label=release" alt="Latest Release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache_2.0-blue?style=flat-square" alt="Apache-2.0 License"></a>
  <img src="https://img.shields.io/badge/Platform-Android_10%2B_(API_29%2B)-green?style=flat-square" alt="Android 10+">
</p>

**Links:** [Google Play](https://play.google.com/store/apps/details?id=com.bit.agent) · [Website](https://bit.jaswanthsanjay.me) · [GitHub Releases](https://github.com/jaswanthsanjay88/Bit/releases)

## Screenshots

| New Chat | Chat & Code Blocks | Model Store | Voice & Speech Settings | Settings |
|---|---|---|---|---|
| <img src="docs/img/shot_new_chat.png" width="165" alt="BIT new chat screen"/> | <img src="docs/img/shot_chat.png" width="165" alt="BIT chat view"/> | <img src="docs/img/shot_store.png" width="165" alt="BIT Model Store"/> | <img src="docs/img/shot_voice.png" width="165" alt="BIT Voice settings"/> | <img src="docs/img/shot_settings.png" width="165" alt="BIT Settings"/> |

## Why BIT

Modern Android AI apps force a trade-off between cloud-only apps that upload every prompt and local model wrappers without workspace tools. BIT is built for developers, researchers, and privacy-conscious Android users who want both under one interface. It pairs local GGUF, BitNet, Stable Diffusion, and Cactus Whistle speech models with a bring-your-own-key cloud router, explicit tool-approval policies, encrypted on-device storage, and a PRoot Linux terminal, gated by an offline switch that disables all outbound network calls when enabled.

## Key Features

**On-Device Inference**
- Run quantized GGUF text models and vision-language models (with `mmproj` CLIP projectors) via JNI bindings to `llama.cpp` (`:llama-kt`).
- Run 1-bit ternary BitNet models (`I2_S`, `TL1`, `TL2`) via `:bitnet-kt` (`arm64-v8a` native acceleration).
- Generate images locally using Stable Diffusion bundles via prebuilt MNN/QNN runtimes (`DiffusionEngine`).
- Import local `.gguf` files via Android SAF with preflight GGUF validation and private storage copy fallback when providers deny persistent grants.

**Cloud & Hybrid Routing**
- Connect your own keys for OpenAI, Anthropic, Gemini, DeepSeek, Qwen, OpenRouter, local/LAN Ollama, or custom OpenAI-compatible endpoints (`LlmProviderResolver`).
- Access community-routed free models (`FreeModelCatalog`) when in Hybrid or Cloud mode, or block all network egress via Offline mode (`AppMode.OFFLINE`).
- Route traffic through a persistent HTTP/SOCKS5 proxy with Android Keystore-encrypted credentials.

**Agent Harness & Workspace**
- Execute multi-turn tool calls using GBNF constrained decoding (`TwoStageToolRouter`) and multi-format XML/JSON parsers (`CompositeToolParser`).
- Enforce four permission tiers (`REQUEST_REVIEW`, `DEFAULT`, `AUTO`, biometric-gated `TURBO`) with remembered project rules (`ApprovalMode`, `RememberedGrants`).
- Delegate read-heavy research to up to 3 parallel, non-recursive sub-agents with inherited tool denials (`SubagentRunner`, `SubagentTools`).
- Run commands and manage files in Ubuntu or Alpine PRoot Linux workspaces exposed through a PTY terminal and SAF `DocumentsProvider` (`:workspace`).
- Connect external MCP servers (including OAuth callback flow) and Markdown skill packs (`McpPlugin`, `SkillPlugin`).

**Memory, RAG, Voice & Search**
- Store encrypted episodic memories and `.bit`/`.neuron` document RAG packets on-device using `:ums`, `:neuron-packet`, `:memory-vault`, and Android Keystore AES-GCM.
- Transcribe microphone input and Live Voice mode offline with Cactus Whistle (`whistle.cact`, 16.9 MB, 7 languages + auto) and synthesize speech with Piper/Kokoro/VITS (`ai_sherpa_v3`).
- Search and fetch live web pages in online modes via DuckDuckGo Lite HTML, SearXNG, or BYOK Brave/Tavily/Serper (`WebSearchPlugin`).
- Render mathematical formulas natively in Jetpack Compose (`NativeMathRenderer`) with optional biometric app lock and encrypted `.tnbackup` exports.

## Privacy and Data Flow

| Mode / Feature | Stays on Device | Sent Off Device | Recipient |
|---|---|---|---|
| **Offline mode (`AppMode.OFFLINE`)** | Prompts, chat history, Room DB, UMS vault, `.bit` RAG packets, downloaded GGUF/VLM/SD/STT/TTS weights, workspaces | Nothing (`AppRuntimeModePolicy` blocks cloud providers, web tools, MCP, workspaces network features) | None (0 bytes outbound) |
| **Cloud-provider mode (`BOTH` / `CLOUD`)** | API keys (encrypted via Keystore/DataStore), local memories/RAG packets until retrieved into prompt context | Conversation messages, selected memory/RAG snippets, and enabled tool schemas | Configured provider endpoint (OpenAI, Anthropic, Gemini, OpenRouter, DeepSeek, Qwen, Kilo Gateway, Pollinations, Ollama host, or custom URL) |
| **Web search & fetch** | Local files not passed in tool arguments | Search query string (`web_search`) or target page URL (`web_fetch`) | Configured search backend (`lite.duckduckgo.com`, `searx.be` or custom SearXNG host, `google.serper.dev`, `api.tavily.com`, or `api.search.brave.com`) and fetched site hosts |
| **Catalogs & updates (when enabled)** | App state and skip-version preferences | Standard HTTPS GET requests (`User-Agent: BIT-Android-App`) | `bit.jaswanthsanjay.me` / `raw.githubusercontent.com` (curated catalog), `api.github.com` / `github.com` (release APK checks, disabled on Play builds) |

## Install

<p align="left">
  <a href="https://play.google.com/store/apps/details?id=com.bit.agent">
    <img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" alt="Get it on Google Play" height="56"/>
  </a>
</p>

- **Google Play:** Install `com.bit.agent` directly from [Google Play](https://play.google.com/store/apps/details?id=com.bit.agent).
- **GitHub Releases:** Download `app-arm64-v8a-release.apk` (recommended for phones), `app-x86_64-release.apk`, or `app-universal-release.apk` from [GitHub Releases](https://github.com/jaswanthsanjay88/Bit/releases).
- **Initial model setup:** After launch, download GGUF/VLM/SD/TTS weights or Cactus Whistle STT inside **Model Store**, import a local `.gguf` file via **Import**, or add a cloud API key under **Settings -> Services and models**.

## Build from Source

**Prerequisites** (verified against [`app/build.gradle.kts`](app/build.gradle.kts), [`gradle/libs.versions.toml`](gradle/libs.versions.toml), and [`.github/workflows/release.yml`](.github/workflows/release.yml)):

| Tool | Version | Notes |
|---|---|---|
| JDK | `17` (Temurin recommended) | Required by Gradle and all 10 modules (`JavaVersion.VERSION_17`) |
| Android SDK | Compile `37`, Target `36`, Min `29` | Install via Android Studio or `sdkmanager` |
| Android NDK | `28.2.13676358` | Required to compile native C++/JNI modules |
| CMake | `3.22.1` | Required for native builds |

```bash
git clone https://github.com/jaswanthsanjay88/Bit.git
cd Bit

# Optional: run unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build release APKs (falls back to debug signing when no release keystore is configured)
./gradlew assembleRelease
```

Native `llama.cpp` sources and prebuilt `arm64-v8a` `libbitnet_engine.so` and `libcactus.a` are checked into the repository; set `sdk.dir` in `local.properties` if building outside CI.

## Architecture

```mermaid
flowchart LR
    UI["Compose UI & ViewModels\n(ChatViewModel, HomeScreen)"] --> Policy{"AppRuntimeModePolicy\nOffline vs Hybrid/Cloud"}
    Policy -->|"Pure local chat"| Local["LLMService (:inference)\nGGUF / VLM / BitNet / Cactus STT"]
    Policy -->|"Agent turn"| Harness["AgentLoop & AgentHarnessEngine\nSubagentRunner & ApprovalMode"]
    Harness --> Local
    Harness --> Cloud["LlmProviderResolver\nBYOK & Free Gateway (OkHttp/SSE)"]
    Harness --> Tools["AgentToolRegistry\nWorkspace PRoot / WebSearch / MCP / Skills"]
    Tools --> Storage[("Local Storage\nRoom DB, UMS Vault, Neuron RAG, Memory")]
    Local --> Storage
```

Further implementation details live in [Agent Harness Architecture](docs/AGENT_HARNESS_ARCHITECTURE.md).

| Module | Responsibility | Link |
|---|---|---|
| `:app` | Compose UI, ViewModels, `AgentLoop`, cloud providers, Room DB, Model Store, foreground services, updater | [`app/`](app/build.gradle.kts) |
| `:llama-kt` | Kotlin SDK + C++/JNI bindings to `llama.cpp` (`-O3`, KleidiAI on `arm64-v8a`, GBNF, multimodal CLIP, KV cache) | [`llama-kt/`](llama-kt/build.gradle.kts) |
| `:bitnet-kt` | 1-bit ternary (`I2_S`/`TL1`/`TL2`) inference engine wrapper using `libbitnet_engine.so` | [`bitnet-kt/`](bitnet-kt/build.gradle.kts) |
| `:cactus-whistle` | Native C++ JNI bridge linking `libcactus.a` (v4.2.2) for on-device Whistle STT (`whistle.cact`) | [`cactus-whistle/`](cactus-whistle/build.gradle.kts) |
| `:workspace` | PRoot Linux container runtime, Ubuntu/Alpine rootfs installer, PTY shell bridge, and file utilities | [`workspace/`](workspace/build.gradle.kts) |
| `:ums` | C++/JNI Unified Memory System encrypted key-value, vector, and document database | [`ums/`](ums/build.gradle.kts) |
| `:neuron-packet` | C++/JNI LZ4-compressed, AES-GCM-encrypted `.bit`/`.neuron` portable RAG packet format | [`neuron-packet/`](neuron-packet/build.gradle.kts) |
| `:memory-vault` | Block-based episodic memory store used by legacy vault adapters | [`memory-vault/`](memory-vault/build.gradle.kts) |
| `:system_encryptor` | Native C++ cryptographic helpers and security policy audit log | [`system_encryptor/`](system_encryptor/build.gradle.kts) |
| `:file_ops` | Native C++ path-guard/file-I/O library module (compiled in build; currently unused by `:app` Kotlin code) | [`file_ops/`](file_ops/build.gradle.kts) |

## Design Decisions

1. **Out-of-process `:inference` foreground service (`LLMService`)**
   - *Problem:* Loading multi-gigabyte GGUF models directly in the UI process triggers OOM kills during backgrounding and exposes UI state to native crashes.
   - *Decision:* Isolate `llama-kt` / `DiffusionEngine` inside `com.bit.service.LLMService` (`android:process=":inference"`) bound via AIDL (`LlmModelWorker`).
   - *Trade-off:* Adds IPC serialization overhead and requires managing `ParcelFileDescriptor` transfers for SAF URIs.

2. **CPU-only `llama.cpp` with KleidiAI instead of Vulkan (`GGML_VULKAN OFF`)**
   - *Problem:* Mobile GPU compute via Vulkan hit TDR watchdog resets (~6s limit) and ~489 MB pinned host memory overhead on tested Adreno GPUs ([`CMakeLists.txt`](llama-kt/src/main/cpp/CMakeLists.txt)).
   - *Decision:* Disable `GGML_VULKAN`, compile with `-O3` even in debug APKs, and enable `GGML_CPU_KLEIDIAI` for runtime `dotprod`/`i8mm`/`SVE` dispatch on `arm64-v8a`.
   - *Trade-off:* Sacrifices potential prefill speedup on high-end desktop-class mobile GPUs to avoid driver crashes across Android devices.

3. **Pure Jetpack Compose native math renderer (`NativeMathRenderer`)**
   - *Problem:* Embedding KaTeX inside per-message `WebView` instances caused severe scroll jank on long derivations and increased asset size.
   - *Decision:* Parse LaTeX math ASTs directly into Compose canvas/layout blocks (`NativeMathRenderer.kt`) and remove bundled KaTeX fonts/JS.
   - *Trade-off:* Less obscure LaTeX macro coverage than full KaTeX, but smooth Compose scrolling with zero WebView allocations.

4. **Copy fallback for non-persistable SAF Downloads imports (`SafAccess`)**
   - *Problem:* Android's `DownloadStorageProvider` (`msf:` URIs) often rejects `takePersistableUriPermission` or revokes transient grants across restarts, causing `Permission Denial` on subsequent loads.
   - *Decision:* Verify persisted grants after picking and copy non-persistable or Downloads-provider models into app-private `models/imported/` storage (`PathType.FILE`).
   - *Trade-off:* Temporarily duplicates storage space when importing via Downloads, so full internal storage requires freeing space or re-picking from a persistable provider.

## Android Permissions

BIT declares `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `RECORD_AUDIO`, `CAMERA`, `POST_NOTIFICATIONS`, `POST_PROMOTED_NOTIFICATIONS`, `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `VIBRATE`, `USE_BIOMETRIC`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM` / `SET_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, and `REQUEST_INSTALL_PACKAGES`. Runtime permissions (`RECORD_AUDIO`, `CAMERA`, `POST_NOTIFICATIONS`) are requested only when using those features.

See [docs/PERMISSIONS.md](docs/PERMISSIONS.md) for the complete permission-by-permission breakdown.

## Testing, Troubleshooting & Roadmap

- **Run unit tests:** `./gradlew testDebugUnitTest` (on Windows: `.\gradlew.bat testDebugUnitTest`).
- **Troubleshooting:**
  - *Out of memory loading a local GGUF:* Use a smaller quantization (e.g., `Q4_K_M` or 1-bit `Bonsai`), lower context size in Model Config, or enable KV cache quantization.
  - *Slow builds on first clone:* NDK `28.2.13676358` and CMake `3.22.1` compile `llama.cpp`, `:cactus-whistle`, and `:ums` natively; subsequent incremental builds reuse `.cxx` caches.
  - *Downloads GGUF fails after restart (older imports):* Tap **Re-select File** on the Inference Notice dialog to refresh the grant or copy the model into app storage.
- **Known limitations:** `:cactus-whistle` targets `arm64-v8a` for real native transcription (`x86_64` builds use a stub in [`cactus_whistle_jni.cpp`](cactus-whistle/src/main/cpp/cactus_whistle_jni.cpp)); `libbitnet_engine.so` uses a prebuilt `arm64-v8a` binary unless local `scratch/BitNet` SDK sources are provided; `:file_ops` native code is compiled but unused by `:app`.
- **Roadmap:** Complete UI migration of remaining `:file_ops` / `:memory-vault` adapters onto `:ums`, expand automated UI instrumentation tests across device tiers, and add formal third-party license aggregation.

## Support

Development of BIT is independent and open source. If you find it useful and want to support ongoing work, you can support the author here:

<a href="https://buymeacoffee.com/jaswanthsanjay">
  <img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me A Coffee" height="44"/>
</a>

## Contributing, Security & License

- **Contributing:** Read [`CONTRIBUTING.md`](CONTRIBUTING.md) and open pull requests against `master`.
- **Model Store catalog:** To add, update, or remove a curated model by pull request, read [`docs/model-store.md`](docs/model-store.md).
- **Security reporting:** Do not file public GitHub issues for security vulnerabilities. **TODO:** Add a dedicated security contact email or `SECURITY.md` with private disclosure instructions.
- **License:** Licensed under the **Apache License 2.0** — see [`LICENSE`](LICENSE) (authored by Jaswanth Sanjay).
- **Third-party notices:** See [`NOTICE`](NOTICE). Core native/open-source components include `llama.cpp`, Cactus Whistle (`libcactus.a`), `sherpa-onnx` TTS (`ai_sherpa_v3`), Stable Diffusion MNN/QNN (`ai_sd`), `PRoot`, Eclipse `JGit`, `Compose`, and `AndroidLiquidGlass` (`backdrop` / `liquid`). **TODO:** Add a generated `THIRD_PARTY_NOTICES.md` covering full upstream copyright texts.
