# BIT Unified Open-Target Resolution Matrix

All clickable file links, markdown `[text](path)`, inline file citations, Changes rows, diff rows, and preview buttons pass through one shared resolver (`com.bit.workspace.OpenTargetResolver`) scoped strictly to `(chatId, runId, workspaceId, relativePath, line?)`.

| Source / Target | Extension / Pattern | Resolution Scope | Action Taken | Fallback / Error Handling |
|---|---|---|---|---|
| Chat markdown / Activity / Changes row | `.html`, `.htm`, `.xhtml` | Active `workspaceId` root only (no cross-chat jump) | Opens in `WebPreviewSheet` over `https://appassets.bit.local/ws/<wsId>/<relPath>` (relative CSS/JS/ES modules/fetch supported) | Missing file shows Snackbar `"File not found: <name>"` with **Find** dialog; **Open in browser** serves via loopback `127.0.0.1:<port>` bridge |
| Markdown / Changes / Workspace tree | `.apk` | Active `workspaceId` root only | Installs via `FileProvider` (`${applicationId}.fileprovider`) + `ACTION_VIEW` (`application/vnd.android.package-archive`) | If API 26+ unknown-sources permission not granted, opens system toggle & prompts retry |
| Code, configs & text | `.kt`, `.py`, `.ts`, `.js`, `.java`, `.c`, `.cpp`, `.rs`, `.go`, `.sh`, `.xml`, `.css`, `.txt`, `.log`, `Dockerfile`, etc. | Active `workspaceId` root | Opens in-app viewer/editor (`WorkspaceFileViewerSheet` / `SoraCodeEditor`) at optional `line` | Missing -> `"File not found"` + **Find** |
| Markdown docs | `.md`, `.markdown`, `.mdx` | Active `workspaceId` root | Opens rendered Markdown viewer with TOC/source toggle | Missing -> `"File not found"` + **Find** |
| Images / Vector / Animated | `.png`, `.jpg`, `.jpeg`, `.webp`, `.heic`, `.svg`, `.gif` | Active `workspaceId` root | Opens interactive zoom/pan/swipe viewer (SVG/GIF animated) | Share / external open via `FileProvider` |
| Media | `.mp4`, `.mkv`, `.webm`, `.mov`, `.mp3`, `.wav`, `.m4a`, `.aac`, `.ogg`, `.flac` | Active `workspaceId` root | Opens in-app media player with scrubber, speed, fullscreen | Audio/video external chooser fallback |
| PDF | `.pdf` | Active `workspaceId` root | Opens in-app paged PDF viewer with zoom & text search | External chooser via `FileProvider` |
| Structured Data & Tables | `.json`, `.yaml`, `.yml`, `.toml`, `.csv`, `.tsv` | Active `workspaceId` root | JSON/YAML/TOML tree + raw toggle; CSV/TSV sticky header scrollable grid + sort/search | Share / open raw |
| Archives & Fonts | `.zip`, `.tar`, `.gz`, `.tgz`, `.7z`, `.ttf`, `.otf`, `.woff*` | Active `workspaceId` root | Archive entry browser & extract; Font live waterfall specimen | Share / external chooser |
| Unknown binary | Any other binary file | Active `workspaceId` root | Hex + ASCII inspector (`FileViewer`) + `"Open externally"` (`FileProvider` chooser) | Toast `"No installed app can open <name>"` if zero handlers |
| Traversal or foreign workspace path | `../...` or `/workspaces/<otherId>/...` | Rejected cleanly | Returns `OpenTargetResolution.InvalidScope` (never silently opens wrong chat's files) | Toast/Snackbar scope rejection |
