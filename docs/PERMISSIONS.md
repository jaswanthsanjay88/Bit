# Android Permissions Reference

Permissions declared in [`app/src/main/AndroidManifest.xml`](../app/src/main/AndroidManifest.xml). Feature-gated permissions are requested at runtime only when you use the corresponding capability.

| Permission | Scope | Purpose in BIT |
|---|---|---|
| `INTERNET` | Normal | Cloud provider API requests (Hybrid/Cloud mode), Model Store weights, PRoot rootfs downloads, web search/fetch, remote MCP servers, and GitHub update checks. Blocked at the provider/tool gate when `AppMode.OFFLINE` is active. |
| `ACCESS_NETWORK_STATE` | Normal | Checks connectivity before cloud requests and shows offline status indicators. |
| `ACCESS_WIFI_STATE` | Normal | Enforces Wi-Fi-only download preferences and manages the local HTTP server Wi-Fi lock. |
| `CHANGE_WIFI_MULTICAST_STATE` | Normal | Supports local network discovery for local workspace/server connections. |
| `RECORD_AUDIO` | Runtime | Microphone dictation (Cactus Whistle offline STT or Android speech service) and Live Voice mode. |
| `CAMERA` | Runtime | Camera capture for VLM image prompts and QR scanning. |
| `POST_NOTIFICATIONS` | Runtime (API 33+) | Progress and completion alerts for background model downloads, agent runs, and reminders. |
| `POST_PROMOTED_NOTIFICATIONS` | Runtime (API 36+) | Live ongoing progress chips for active agent runs on Android 16+. |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | Manifest | Keeps `:inference` model sessions, `BitAgentService`, and `ModelDownloadService` alive while backgrounded. |
| `WAKE_LOCK` | Normal | Holds a `PARTIAL_WAKE_LOCK` during active agent runs so OEM battery managers do not suspend inference mid-turn. |
| `VIBRATE` | Normal | Haptic feedback on controls and notifications. |
| `USE_BIOMETRIC` | Normal / Hardware | Optional app lock and fingerprint gate required to switch tool permissions to `TURBO`. |
| `RECEIVE_BOOT_COMPLETED` | Normal | Re-registers scheduled reminders and automations after device reboot. |
| `SCHEDULE_EXACT_ALARM` / `com.android.alarm.permission.SET_ALARM` | Special / Normal | Fires user-scheduled reminders and agent alarm actions on time. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Settings intent | Optional prompt asking Android to exempt BIT from background killing during long local inference or downloads. |
| `REQUEST_INSTALL_PACKAGES` | Settings toggle | Allows the GitHub release updater (`ENABLE_GITHUB_UPDATES`) to hand downloaded APK updates to Android's package installer. |
