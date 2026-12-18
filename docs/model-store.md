# BIT Model Store

The BIT Model Store merges a built-in fallback catalog in [`ModelStoreRepository.kt`](../app/src/main/java/com/bit/repo/ModelStoreRepository.kt) with the remote catalog in [`site/api/models.json`](../site/api/models.json). On first launch, BIT fetches `https://bit.jaswanthsanjay.me/api/models.json` (with fallbacks to `https://raw.githubusercontent.com/jaswanthsanjay88/Bit/master/site/api/models.json` and `/api/models`) and writes `curated_models_cache.json` with a 24-hour TTL. Valid remote entries override built-ins with the same `id`, while built-ins stay available offline or if a remote entry fails validation.

## Update the store by pull request

The Model Store catalog changes only when a pull request targeting `master` is merged. Direct unreviewed edits and broken download links are not accepted.

### Add a model

1. Fork `https://github.com/jaswanthsanjay88/Bit` and create a branch from `master`.
2. Open [`site/api/models.json`](../site/api/models.json) and add one JSON object inside the `"models"` array.
3. Fill in all required fields (`id`, `name`, `url`, `sha256`) plus `sizeBytes`, `minRamGb`, `type`, and optional `license` from the table below.
4. Confirm the JSON is valid and test the model file on an Android device in BIT.
5. Open a pull request using the [Model Store PR template](../.github/PULL_REQUEST_TEMPLATE/model-store.md).

For Hugging Face models, pin `url` to a commit SHA (`.../resolve/<commit-sha>/<path>`) rather than `main`. Run `python3 tools/model_store_pin.py <huggingface-file-url>` (using [`tools/model_store_pin.py`](../tools/model_store_pin.py)) to print the pinned URL, `sha256`, and `sizeBytes`, or read `lfs.oid` and commit SHA from the Hugging Face file page or API. Because both the URL and checksum are pinned, any upstream model update requires a new pull request.

### Update or remove a model

- **Update:** Edit the entry with the matching `id` in [`site/api/models.json`](../site/api/models.json) and open a pull request. `mergeCuratedCatalog()` replaces the built-in entry with the valid remote override. If a remote entry fails validation, BIT keeps the built-in entry.
- **Remove:** Delete a remote-only object from `models.json`, or set `"removed": true` on the entry (`{"id": "...", "removed": true}`) to hide a model that is also in the built-in APK fallback. Old APKs safely skip entries with `"removed": true`.

## Entry fields

Field parsing is defined in `parseCuratedJson()` in [`ModelStoreRepository.kt`](../app/src/main/java/com/bit/repo/ModelStoreRepository.kt).

| Name | Type | Required | Example | Notes |
|---|---|---|---|---|
| `id` | string | Yes | `"qwen3.5-0.8b-q4km"` | Unique catalog ID. |
| `name` | string | Yes | `"Qwen 3.5 0.8B"` | Display name in Model Store (optional when `removed` is `true`). |
| `url` | string | Yes | `"https://huggingface.co/.../Qwen3.5-0.8B-Q4_K_M.gguf"` | Direct HTTP/HTTPS download URL (optional when `removed` is `true`). |
| `type` | string | No | `"GGUF"` | Default `"GGUF"`. Allowed: `GGUF` (`LLM`), `SD` (`DIFFUSION`), `TTS`, `STT`, `VLM` (`VISION`), `EMBEDDING` (`EMBED`). |
| `description` | string | No | `"Ultra-lightweight chat model..."` | Default `""`. Short card summary. |
| `size` | string | No | `"600 MB"` | Default `"Unknown"`. Human-readable download size. |
| `sizeBytes` | integer | No | `629145600` | Required positive number by PR CI (unless `removed` is `true`). |
| `minRamGb` | integer | No | `4` | Required positive number by PR CI (unless `removed` is `true`). |
| `sha256` | string | Yes (new/changed) | `"e3b0c442..."` | Required 64-hex SHA-256 for new/changed entries (unless `removed` is `true`). Verified after download; mismatch deletes file. Legacy unchanged entries without it remain valid in CI. |
| `license` | string | No | `"Apache-2.0"` | Optional license identifier shown in model details (`ModelDetailSheet`). |
| `removed` | boolean | No | `false` | Set `true` to hide an entry (including built-ins) without an APK release. |
| `tags` | string[] | No | `["Chat", "Tool Calling"]` | Default `[]`. Search and badge labels. |
| `isZip` | boolean | No | `false` | Default `false`. `true` for ZIP archives (SD, TTS, STT). |
| `runOnCpu` | boolean | No | `false` | Default `false`. Forces CPU execution (for SD CPU packs). |
| `projectorUrl` | string | No | `"https://.../mmproj-model-f16.gguf"` | Default `null`. Multimodal projector URL for `VLM` entries. |
| `textEmbeddingSize` | integer | No | `768` | Default `768`. Vector size for `EMBEDDING` models. |
| `requiresNPU` | boolean | No | `false` | Default `false`. `true` for Snapdragon QNN/NPU packs. |
| `chipsetSuffix` | string | No | `"qnn2.28"` | Default `null`. Target chipset tag when `requiresNPU` is `true`. |
| `icon` | string | No | `"qwen"` | Default `null`. Built-in brand icon key. |
| `iconUrl` | string | No | `"https://.../qwen.png"` | Default `null`. Fallback icon image URL. |

## Example entry

Taken from [`site/api/models.json`](../site/api/models.json):

```json
{
  "id": "qwen3.5-0.8b-q4km",
  "name": "Qwen 3.5 0.8B",
  "description": "Ultra-lightweight chat model with tool calling support. Perfect for low-RAM devices.",
  "type": "GGUF",
  "url": "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
  "size": "600 MB",
  "sizeBytes": 629145600,
  "minRamGb": 4,
  "icon": "qwen",
  "iconUrl": "https://unpkg.com/@lobehub/icons-static-png@1.95.0/dark/qwen.png",
  "tags": ["Chat", "Tool Calling", "Tested"],
  "isZip": false,
  "runOnCpu": false
}
```

## Automated CI and review rules

Pull requests changing [`site/api/models.json`](../site/api/models.json) run [`.github/workflows/model-store.yml`](../.github/workflows/model-store.yml), which checks:

- Valid JSON with a top-level `"models"` array.
- Non-empty, unique `id` values across all entries.
- Valid `type` values.
- Positive `sizeBytes` and `minRamGb` numbers (skipped when `removed` is `true`).
- Required 64-character hex `sha256` on every new or changed entry (unless `removed` is `true`), and valid 64-character hex whenever `sha256` is set.
- `HEAD` requests returning HTTP `200` or `302` for new or changed download URLs (`url` and `projectorUrl`, retried twice on failure).

Before merging, the maintainer also verifies:

- The upstream `license` allows redistribution and direct download.
- The `size`, `sizeBytes`, and `sha256` match the hosted weight file.
- The quantization and architecture run in BIT without crashes at the stated `minRamGb`.

## When changes appear in the app

1. Merging to `master` updates raw GitHub immediately and serves the new JSON at `https://bit.jaswanthsanjay.me/api/models.json` once the site deploys.
2. When a user opens Model Store and `curated_models_cache.json` is older than 24 hours, BIT shows the cached catalog at once and refreshes in the background without blocking the UI. If the fetch fails, the cached catalog is kept.
3. Users can also pull immediate updates at any time using the Refresh button in Model Store.
