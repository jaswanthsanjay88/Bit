## Model Store Change

- **Model ID(s):**
- **Action:** Add / Update / Remove (`removed: true`)
- **Upstream repository / source:**
- **License:**
- **Quantization & architecture:**
- **Minimum RAM tested (GB):**
- **Exact `sizeBytes`:**
- **SHA-256 checksum (64 hex chars):**

## Review Checklist

- [ ] Upstream `license` allows redistribution and direct download (and `"license"` is set in `models.json`).
- [ ] Download links (`url`, and `projectorUrl` if set) return HTTP `200` or `302` to a `HEAD` request.
- [ ] `size`, `sizeBytes`, and optional `sha256` match the hosted artifact.
- [ ] Quantization and architecture load and run cleanly in BIT on a real device at the stated `minRamGb`.
- [ ] [`site/api/models.json`](../../site/api/models.json) passes [`.github/workflows/model-store.yml`](../../.github/workflows/model-store.yml) (valid JSON, unique `id`, valid `type`, positive `sizeBytes`/`minRamGb`, valid `sha256`, live URLs).
- [ ] Old APKs still parse [`site/api/models.json`](../../site/api/models.json) safely.
