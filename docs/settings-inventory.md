# BIT Settings Inventory

Inventory of pre-existing settings screens, sections, controls, and persisted DataStore keys in `com.bit` prior to the Appearance + Liquid Glass merge. All existing controls remain reachable and functional after the merge.

## 1. Settings Navigation & Dashboard (`SettingsScreen.kt`)

| Group / Category ID | Screen Title | Source File(s) | Entry Controls & Destination |
|---|---|---|---|
| Dashboard root (`null`) | Settings | `SettingsScreen.kt` | Search field (`SETTINGS_SEARCH_INDEX`), grouped category rows (`SettingsHomeRow`) |
| `chat` | Responses & Chat | `GeneralSettingsSection.kt` | `llmSettingsSection`, `systemPromptSection`, `chatSettingsSection` |
| `services` | Services & Models | `ServicesAndModelsSection.kt`, `HuggingFaceTokenSection.kt`, `ModelDownloadCards.kt` | Installed LLMs + `ConfigEditorPanel`, RAG embeddings navigation, Hugging Face token manager |
| `voice` | Voice Settings | `TtsSettingsSection.kt` | `ttsSettingsSection`, `sttSettingsSection` |
| `usage` | Usage & Statistics | `UsageStatsScreen.kt`, `UsageStatsData.kt` | External route callback `onUsageClick` (tokens, costs, cache, code diffs) |
| `agent_behavior` | Agent Behavior | `SettingsScreen.kt` (`agentBehaviorSection`) | Approval & Safety mode, Queued messages (`SteeringMode`), Max tool calls per run slider |
| `mcp` | MCP Servers | `McpServersScreen.kt` | Remote MCP & SSE tool server management |
| `skills` | Agent Skills | `SkillsScreen.kt` | Skill manager, prompt injections, tool workflows |
| `github` | GitHub Integration | `ConnectGitHubScreen.kt` | Device Flow sign-in, encrypted token storage, repo cloning |
| `workspaces` | Linux Workspaces | `WorkspaceHostScreen.kt` | PRoot Linux sandboxes (Ubuntu/Alpine) & terminal |
| `web_access` | Web Access (BIT in Browser) | `WebAccessScreen.kt` | LAN server toggle, port, access token |
| Operating Mode & Privacy (inline dashboard) | Operating Mode & Privacy | `SettingsScreen.kt` | `AppMode` toggle (`BYOK & Agent` / `Offline Only`), `Show site icons` toggle |
| System Action (inline dashboard) | Background Runtime | `SettingsScreen.kt` | Battery optimization exemption launcher |
| `theme` | Appearance & Theming | `ThemeSettingsSection.kt` | Color Mode, Wallpaper Colors, Preset Themes, Font Family, Custom Fonts, Font Scale |
| `hardware` | Hardware Tuning | `GeneralSettingsSection.kt` (`hardwareTuningSection`) | Hardware-based tuning toggle, Performance Mode selector, SoC profile + Rescan |
| `benchmark` | Model Benchmark & Eval | `BenchmarkScreen.kt` | GGUF TTFT/decode TPS & BFCL accuracy evaluation |
| `storage` | Storage & Diagnostics | `StorageManagementSection.kt`, `DataManagementSection.kt` | Storage breakdown/cleanup, WebDAV cloud backup, local export/import/reset |
| `about` | About BIT | `GeneralSettingsSection.kt` (`aboutSection`), `EndCredits.kt`, `UpdateScreen.kt` | Version, commit metadata, developer credits overlay, updates |
| `intelligence` (in `SETTINGS_SEARCH_INDEX` / helpers) | Intelligence & Tools | `GeneralSettingsSection.kt` (`generalSettingsSection`, `aiMemorySection`, `imageGenerationSection`) | Tool calling engine, built-in plugins (Web Search, Workspace, System Info, Memory Vault), Image blur |

## 2. Existing Appearance & Theming Controls (`ThemeSettingsSection.kt`)

| Setting | Current Type | Current Backing Store (`AppSettingsDataStore.kt`) |
|---|---|---|
| Color Mode | 3-option row (`System`, `Light`, `Dark`) | `COLOR_MODE` (`"SYSTEM"`, `"LIGHT"`, `"DARK"`) |
| Wallpaper Colors (Material You) | Switch (visible only API 31+) | `DYNAMIC_COLOR_ENABLED` |
| Preset Color Palettes | 2-column grid of 10 manual themes (`BitPresetThemes`, hidden when dynamic color is on) | `THEME_PRESET_ID` (default `"bit_default"`) |
| App Typography (Font Family) | 5 built-in options (`MANROPE`, `GOOGLE_SANS`, `SYSTEM`, `MAPLE_MONO`, `GOOGLE_SANS_CODE`) + `.ttf/.otf` custom importer & manager | `FONT_FAMILY`, `CUSTOM_FONT_PATH` |
| Font Scale | Slider `0.85x..1.30x` (`steps = 8`) + `Live Typography Preview` card (scheduled for removal) | `FONT_SCALE` (default `1.0f`) |

## 3. All Persisted Preferences (`AppSettingsDataStore.kt`)

- **Operating Mode & Model Selection:** `app_mode`, `last_active_provider_type`, `last_chat_id`, `last_model_id`, `active_persona_id`, `ask_model_reload_dialog`
- **LLM & Chat Behavior:** `streaming_enabled`, `chat_memory_enabled`, `speed_mode_enabled`, `thinking_mode_enabled`, `agent_mode_enabled`, `code_highlight_enabled`, `image_blur_enabled`, `editor_font_size`, `editor_word_wrap`, `global_system_prompt`, `global_prepend_prompt`, `global_postpend_prompt`
- **Agent & Safety:** `approval_mode`, `steering_mode`, `max_tool_calls_per_run`, `tool_calling_enabled`, `tool_calling_bypass_enabled`, `show_raw_model_output`, `ai_memory_enabled`, `security_mode`
- **Appearance (Existing):** `color_mode`, `dynamic_color_enabled`, `theme_preset_id`, `font_family`, `custom_font_path`, `font_scale`
- **Privacy & Web:** `show_site_icons`, `web_search_provider`, `web_search_api_key`, `web_search_base_url`, `hugging_face_token`
- **Voice & Server:** `load_tts_on_start`, `stt_threads`, `stt_language`, `local_server_enabled`, `local_server_port`, `local_server_token`
- **Hardware & Backup:** `hardware_profile_json`, `hardware_tuning_enabled`, `performance_mode`, `webdav_url`, `webdav_username`, `webdav_password`, `webdav_path`, `webdav_auto_backup`, `webdav_auto_backup_hours`
- **Profile, Migrations & Notices:** `profile_name`, `profile_email`, `profile_phone`, `showcase_seen`, `has_seen_memory_import_prompt`, `chat_kind_migration_completed`, `chat_kind_migration_failed`, `donation_notice_dismissed`, `donation_dismissed_at`, `app_session_count`

## 4. Merge Mapping into New Appearance & Settings Architecture

1. **Preserve every existing BIT control** (`AppMode`, `ApprovalMode`, `SteeringMode`, `Max tool calls`, `Show site icons`, Fonts + custom font import, `FontScale`, MCP, Skills, GitHub, Workspaces, Web Access, Voice TTS/STT, Hardware Tuning, Benchmark, Storage/WebDAV, Diagnostics, About).
2. **Extend Appearance (`theme` route / section) with Harness Appearance capabilities:**
   - **Workspace layout:** `Auto` / `Phone` / `Desktop` (`WORKSPACE_LAYOUT`)
   - **Motion blur while scrolling:** Switch (`MOTION_BLUR_ENABLED`, default `false`)
   - **Theme:** 2x2 preview cards including `System`, `Light`, `Dark`, and new `AMOLED` (`ColorMode.AMOLED`) with 350 ms smooth animated crossfade
   - **Wallpaper colors:** Always visible with API < 12 disabled caption; AMOLED surface override
   - **Color palette:** 12 seeded M3 palettes (`Blue`, `Ocean`, `Indigo`, `Lavender`, `Orchid`, `Rose`, `Coral` default, `Amber`, `Lime`, `Forest`, `Teal`, `Slate`) + 4-quadrant discs, dimmed when Wallpaper colors is active
   - **Your palettes:** Custom palette creator bottom sheet (max 8 saved palettes, HSV + hex, WCAG >= 4.5:1 validation/auto-adjustment, Rename/Edit/Delete)
   - **Progress bar style:** `Flat` / `Squiggly` live-preview cards (`PROGRESS_BAR_STYLE`) wired app-wide
   - **Chat layout:** Live mini conversation preview card + `Compact` / `Default` / `Comfortable` segmented preset + `Line spacing` (`1.2x..2.0x`) & `Side margins` (`8..28 dp`) discrete sliders with tap-to-edit & haptics, backed by `ChatLayoutPrefs`
   - **Canvas backdrop:** App-private photo/artwork copy + `Dim` (`0..80%`) & `Blur` (`0..24 dp`) sliders + `Remove` behind Chat & Code screens
   - **Glass effects:** `On` / `Reduced` / `Off` selector (`GLASS_EFFECT_MODE`) with automatic frame-budget degradation
   - **Reset all appearance** with Undo snackbar, and remove the legacy `Live Typography Preview` card.
3. **Settings Registry & Deep-Link Highlighting:** Expand `SETTINGS_SEARCH_INDEX` across every individual setting (existing BIT settings + all new Appearance entries) with category breadcrumbs, scroll-to-target, and a 1.2 s pulsing highlight border.

## 5. Part B Settings IA & Providers Redesign Mapping

### Dashboard Before vs After (`SettingsScreen.kt`)

| Before (Group / Order) | After (Group / Order) | Row Style & Trailing Value | Destination / Notes |
|---|---|---|---|
| 1. `MODELS & CHAT` | 1. **Mode and privacy** (`tertiaryContainer` tiles) | Inline `Thinking mode` segmented pill (`BYOK and Agent` / `Offline only`) + live crossfading footer; `Show site icons` switch + privacy footer | Preserves `AppMode` & `showSiteIcons` |
| 2. `AGENTS & TOOLS` | 2. **Models and chat** (`primaryContainer` tiles) | One-line `SettingsRow` + chevron; `Services and models` shows live active model name | `chat`, `services`, `voice` |
| 3. `OPERATING MODE & PRIVACY` | 3. **Agent and tools** (`secondaryContainer` tiles, hidden in Offline mode) | One-line `SettingsRow` + chevron; `MCP servers` shows `"N connected"` from `McpManager.syncingStatus` | `agent_behavior`, `skills`, `mcp`, `workspaces`, `github`, `web_access` |
| 4. `SYSTEM & PERFORMANCE` | 4. **System** (`surfaceContainerHighest` tiles) | One-line `SettingsRow`; `Background runtime` shows `"Unrestricted"` / `"Optimized"` pill; `Appearance and theming` shows `"<Theme>, <Palette>"`; `Usage and statistics` moved here | `background_runtime`, `theme`, `hardware`, `benchmark`, `storage`, `usage` (`onUsageClick`) |
| 5. `ABOUT` | 5. **About** (`surfaceContainerHighest` tile) | One-line `SettingsRow`; `About BIT` shows `viewModel.appVersion` trailing text | `about` (version, updates, release notes, credits) |

### Search & Deep-Link UX
- Dashboard search moved from top inline box to bottom floating **56 dp glass search capsule** (slides down off-screen when scrolling down, slides back on scroll up, expands into full-screen search overlay with grouped `SETTINGS_SEARCH_INDEX` results & 1.2 s target highlight pulse).
- Expanded-width screens (`>= 840.dp`) support responsive two-pane List + Detail layout while keeping single-pane navigation on phones.

### Providers Tab (`ProvidersTab.kt`) Verified State vs **Needs backend**
- **Verified & wired:**
  - `FreeModelCatalog.modelsFlow` (`modelName`, `contextSize`, `supportsThinking`, `supportsTools`, `supportsImages`, `rateLimitNote`), `FreeModelCatalog.isSyncing`, `FreeModelCatalog.syncRemoteFreeModels(context)`.
  - `KiloRateLimitTracker.rateLimitState` (`usedRequests`, `maxRequests`, `resetMinutes`, `isHeaderBased`, `isRateLimited`, `lastErrorTimestamp`, `progress`).
  - `ProviderKeyStore` (hardware-backed Android KeyStore `AES256_GCM` + `EncryptedSharedPreferences`).
  - `ExternalModelApiClient.fetchModels`, `ProviderValidator.validateEndpointUrl` & `classifyModelCapabilities`.
- **Needs backend (intentionally omitted rather than fabricated):**
  - Per-provider live health latency ping / usage spend breakdown for custom BYOK API providers (`OpenAI`, `Anthropic`, `Gemini`, etc.) — list rows display configured model name / `"Ready"` instead of synthetic ping/quota numbers.
  - Persistent multi-device Settings cloud sync & last-modified timestamps for individual toggles.

## 6. Model Store, Dock & Sidebar Apple-Grade Revamp

See [modelstore-inventory.md](modelstore-inventory.md) for the complete UI component primitive table, tab-by-tab verified bindings vs **Needs backend** breakdown across Store, Installed, Providers (vertical `Add provider` list + active **In use** summary + clean `6 dp` `UsageMeter`), Advanced, floating Liquid Glass `LensNavBar` Dock, and floating inset `HomeDrawerScreen` Sidebar.
