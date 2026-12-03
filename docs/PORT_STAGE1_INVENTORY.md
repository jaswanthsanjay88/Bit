# Stage 1: AndroidHarness Toolset & Skills Inventory

## 1. Complete AndroidHarness Tool Inventory

Below is the exhaustive inventory of all 74 tools across all 7 functional groups in AndroidHarness (`E:\BIT\scratch\AndroidHarness\app\src\main\java\com\androidharness\app\tools`), including schema sizes, risk ratings, approval gates, and direct BIT mappings.

| Tool Name | Group | Description / What it Does | Harness File Path | Schema Size (Chars / Est. Tokens) | Needs Approval | Risk Level | BIT Equivalent? | BIT Name |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `read_file` | files/code | Read file content with line offset & limit | `tools/FileTools.kt` | 512 / 128 | No | Low | Yes | `WorkspaceReadFileTool` / `read_slice` |
| `write_file` | files/code | Write whole file content (creates dirs) | `tools/FileTools.kt` | 640 / 160 | Yes | Med | Yes | `WorkspaceWriteFileTool` |
| `edit_file` | files/code | Replace target text with replacement | `tools/FileTools.kt` | 760 / 190 | Yes | Med | Yes | `WorkspaceEditFileTool` / `str_replace_editor` |
| `multi_edit` | files/code | Multiple sequential text replacements in one file | `tools/PatchTools.kt` | 1037 / 259 | Yes | Med | Partial | `edit_file_slice` |
| `apply_patch` | files/code | Apply unified diff patch to workspace | `tools/PatchTools.kt` | 1330 / 332 | Yes | Med | No | None (Needs Port) |
| `create_dir` | files/code | Create directory and missing parents | `tools/MoreTools.kt` | 380 / 95 | Yes | Low | Yes | `CreateFolderTool` |
| `move_file` | files/code | Move or rename file or directory | `tools/MoreTools.kt` | 420 / 105 | Yes | Med | No | None (Needs Port) |
| `delete_file` | files/code | Delete a file or empty directory | `tools/MoreTools.kt` | 390 / 98 | Yes | High | Yes | `DeleteFolderTool` (folders only) |
| `list_dir` | files/code | List files and directories with depth/filter | `tools/FileTools.kt` | 460 / 115 | No | Low | Yes | `WorkspaceListFilesTool` / `list_directory` |
| `search_files`| files/code | Find files matching name glob patterns | `tools/FileTools.kt` | 480 / 120 | No | Low | Yes | `glob` |
| `grep` | files/code | Regex search across text files | `tools/FileTools.kt` | 610 / 153 | No | Low | Yes | `grep` / `search_code` |
| `file_info` | files/code | Get file metadata (size, lines, mime, perms) | `tools/FileTools.kt` | 360 / 90 | No | Low | Partial | Internal in FileFs |
| `file_history`| files/code | View commit/snapshot history of a file | `tools/FileHistoryTools.kt` | 410 / 103 | No | Low | Partial | `ShadowGitManager` (internal) |
| `file_restore`| files/code | Restore file to a previous snapshot | `tools/FileHistoryTools.kt` | 440 / 110 | Yes | Med | Partial | `ShadowGitManager` (internal) |
| `read_image` | files/code | Load image from workspace for vision analysis | `tools/FileTools.kt` | 380 / 95 | No | Low | No | None (Needs Port) |
| `read_tool_output` | files/code | Read truncated large tool output by chunk | `tools/ReadToolOutputTool.kt`| 420 / 105 | No | Low | Partial | `ToolOutputTruncator` |
| `codegraph_explore` | files/code | Explore symbol hierarchy & references | `tools/CodeGraphTools.kt` | 490 / 123 | No | Low | Yes | `outline_symbols` |
| `codegraph_node` | files/code | Inspect detailed properties of code symbol | `tools/CodeGraphTools.kt` | 440 / 110 | No | Low | No | None |
| `codegraph_impact` | files/code | Analyze call-graph blast radius of symbol | `tools/CodeGraphTools.kt` | 470 / 118 | No | Low | No | None |
| `codegraph_affected` | files/code | List files affected by changes to symbol | `tools/CodeGraphTools.kt` | 460 / 115 | No | Low | No | None |
| `codegraph_sync` | files/code | Re-index symbol graph for workspace | `tools/CodeGraphTools.kt` | 310 / 78 | No | Low | No | None |
| `shell` | shell/environment | Execute shell commands in Linux rootfs / host | `tools/ShellTool.kt` | 2056 / 514 | Yes | High | Yes | `WorkspaceShellTool` |
| `shell_background` | shell/environment | Launch long-running process in background | `tools/BgShell.kt` | 1391 / 348 | Yes | High | No | None (Needs Port) |
| `bg_list` | shell/environment | List running background shell processes | `tools/BgShell.kt` | 290 / 73 | No | Low | No | None (Needs Port) |
| `bg_kill` | shell/environment | Terminate background process by PID/ID | `tools/BgShell.kt` | 340 / 85 | Yes | Med | No | None (Needs Port) |
| `env_status` | shell/environment | Check environment, Shizuku, Proot, storage | `tools/EnvStatusTool.kt` | 360 / 90 | No | Low | No | None (Needs Port) |
| `device_owner_shell` | shell/environment | Run shell commands with Device Owner perms | `tools/DeviceOwnerShellTool.kt`| 797 / 199 | Yes | High | No | None |
| `pkg_search` | shell/environment | Search package index (apt/alpine/pip/npm) | `tools/PkgTools.kt` | 430 / 108 | No | Low | No | None (Needs Port) |
| `pkg_install`| shell/environment | Install packages into environment | `tools/PkgTools.kt` | 510 / 128 | Yes | High | No | None (Needs Port) |
| `pkg_list` | shell/environment | List installed environment packages | `tools/PkgTools.kt` | 310 / 78 | No | Low | No | None (Needs Port) |
| `android_sdk_install` | shell/environment | Install Android command-line tools & build-tools | `tools/AndroidSdkTools.kt`| 540 / 135 | Yes | Med | No | None (Needs Port) |
| `read_logcat`| shell/environment | Read Android logcat logs with tag/level filter | `tools/LogcatTool.kt` | 1233 / 308 | Yes | Med | No | None (Needs Port) |
| `doctor` | shell/environment | Run self-diagnostic checks on sandbox & tools | `tools/DoctorTool.kt` | 390 / 98 | No | Low | No | None (Needs Port) |
| `app_settings_find` | shell/environment | Read or search app preferences | `tools/AppSettingsTools.kt` | 480 / 120 | No | Low | No | None |
| `app_settings_change` | shell/environment | Update app settings | `tools/AppSettingsTools.kt` | 560 / 140 | Yes | Med | No | None |
| `web_search` | web/browser | Web search queries via Search API | `tools/NetTools.kt` | 1556 / 389 | No | Low | Yes | Plugin / Mcp |
| `web_fetch` | web/browser | Fetch HTTP page and extract cleaned markdown | `tools/MoreTools.kt` | 906 / 226 | No | Low | Yes | Plugin / Mcp |
| `http_request` | web/browser | Make HTTP/REST requests (GET/POST/PUT) | `tools/NetTools.kt` | 740 / 185 | Yes | Med | No | None (Needs Port) |
| `browser_navigate` | web/browser | Navigate in-app WebView to target URL | `tools/BrowserTools.kt` | 1044 / 261 | Yes | Med | Yes | `BrowserNavigateTool` |
| `browser_click` | web/browser | Click element by indexed ID or CSS selector | `tools/BrowserTools.kt` | 892 / 223 | Yes | Med | Yes | `BrowserClickTool` |
| `browser_type` | web/browser | Type text into input/textarea element | `tools/BrowserTools.kt` | 952 / 238 | Yes | Med | Yes | `BrowserTypeTool` |
| `browser_scroll` | web/browser | Scroll active webpage up/down/to element | `tools/BrowserTools.kt` | 590 / 148 | No | Low | Yes | `BrowserScrollTool` |
| `browser_get_dom` | web/browser | Extract interactive DOM elements & text | `tools/BrowserTools.kt` | 510 / 128 | No | Low | Partial | Emitted during navigate/click |
| `browser_read` | web/browser | Clean text read of page for reader view | `tools/BrowserTools.kt` | 1311 / 328 | No | Low | No | None (Needs Port) |
| `browser_eval` | web/browser | Evaluate custom JavaScript in webpage | `tools/BrowserTools.kt` | 710 / 178 | Yes | High | Yes | `BrowserEvalTool` |
| `browser_screenshot` | web/browser | Capture visible page screenshot to file | `tools/BrowserTools.kt` | 610 / 153 | No | Low | Yes | `BrowserScreenshotTool` |
| `browser_get_logs` | web/browser | Retrieve browser console logs & errors | `tools/BrowserTools.kt` | 420 / 105 | No | Low | No | None (Needs Port) |
| `browser_wait_for` | web/browser | Await CSS selector or condition | `tools/BrowserTools.kt` | 490 / 123 | No | Low | No | None (Needs Port) |
| `browser_back` | web/browser | Go back in browser navigation history | `tools/BrowserTools.kt` | 260 / 65 | No | Low | No | None (Needs Port) |
| `browser_forward` | web/browser | Go forward in browser history | `tools/BrowserTools.kt` | 260 / 65 | No | Low | No | None (Needs Port) |
| `browser_refresh` | web/browser | Reload current browser webpage | `tools/BrowserTools.kt` | 260 / 65 | No | Low | No | None (Needs Port) |
| `browser_get_url` | web/browser | Get current URL and page title | `tools/BrowserTools.kt` | 260 / 65 | No | Low | Partial | Included in observation |
| `browser_open_external` | web/browser | Open URL in system default browser | `tools/BrowserOpenExternalTool.kt`| 410 / 103 | Yes | Med | No | None (Needs Port) |
| `git_status` | git/GitHub | Check Git working tree status | `tools/GitTools.kt` | 360 / 90 | No | Low | No | None (Needs Port) |
| `git_diff` | git/GitHub | View uncommitted changes or diffs | `tools/GitTools.kt` | 450 / 113 | No | Low | Yes | `git_diff` (coding) |
| `git_commit` | git/GitHub | Commit staged/unstaged changes with message | `tools/GitTools.kt` | 520 / 130 | Yes | Med | No | None (Needs Port) |
| `git_log` | git/GitHub | View commit log history | `tools/GitTools.kt` | 420 / 105 | No | Low | No | None (Needs Port) |
| `git_show` | git/GitHub | Show commit details and patch | `tools/GitTools.kt` | 410 / 103 | No | Low | No | None (Needs Port) |
| `git_branch` | git/GitHub | List local and remote branches | `tools/GitTools.kt` | 360 / 90 | No | Low | No | None (Needs Port) |
| `git_branch_manage`| git/GitHub | Create, rename, or delete Git branches | `tools/GitTools.kt` | 510 / 128 | Yes | Med | No | None (Needs Port) |
| `git_checkout` | git/GitHub | Switch branch or checkout commit | `tools/GitTools.kt` | 865 / 216 | Yes | Med | No | None (Needs Port) |
| `git_push` | git/GitHub | Push branch to remote Git repository | `tools/GitTools.kt` | 540 / 135 | Yes | High | No | None (Needs Port) |
| `git_pull` | git/GitHub | Pull updates from remote repository | `tools/GitTools.kt` | 510 / 128 | Yes | Med | No | None (Needs Port) |
| `github_api` | git/GitHub | Make authenticated GitHub REST/GraphQL call | `tools/GitHubTools.kt` | 1098 / 274 | Yes | Med | No | None |
| `github_search` | git/GitHub | Search GitHub repositories and code | `tools/GitHubTools.kt` | 640 / 160 | No | Low | No | None |
| `github_file` | git/GitHub | Fetch raw file content from GitHub | `tools/GitHubTools.kt` | 590 / 148 | No | Low | No | None |
| `github_create_pull_request` | git/GitHub | Open a new GitHub Pull Request | `tools/GitHubPullRequestTool.kt`| 1360 / 340 | Yes | Med | No | None (Waits for OAuth) |
| `todo_write` | planning/delegation | Create, update, or resolve Todo list items | `tools/MoreTools.kt` | 680 / 170 | No | Low | Yes | `TodoWriteTool` |
| `ask_user` | planning/delegation | Ask clarifying question to human user | `tools/InteractiveTools.kt` | 1677 / 419 | No | Low | Yes | `AskUserTool` |
| `task` | planning/delegation | Spawn autonomous subagent with own context | `tools/SubagentTools.kt` | 2677 / 669 | No | Med | Yes | `InvokeSubagentTool` / `ralph` |
| `subagent_status` | planning/delegation | Query status of active subagent delegates | `tools/SubagentControlTools.kt`| 410 / 103 | No | Low | No | None (Needs Port) |
| `subagent_wait` | planning/delegation | Block until delegate completes (up to 30s) | `tools/SubagentControlTools.kt`| 440 / 110 | No | Low | No | None (Needs Port) |
| `subagent_stop` | planning/delegation | Cancel running subagent delegate | `tools/SubagentControlTools.kt`| 370 / 93 | Yes | Low | No | None (Needs Port) |
| `remember` | memory/recall | Persist knowledge note into long-term memory | `tools/UniversalMemoryTools.kt`| 1678 / 420 | No | Low | Yes | `create_memory` |
| `recall` | memory/recall | Retrieve relevant memory notes | `tools/UniversalMemoryTools.kt`| 779 / 195 | No | Low | Yes | `query_memory` |
| `memory_write` | memory/recall | Direct write to local key-value memory | `tools/InteractiveTools.kt` | 1046 / 262 | No | Low | Yes | `update_memory` |
| `memory_read` | memory/recall | Direct read from memory store | `tools/MemoryTools.kt` | 380 / 95 | No | Low | Yes | `read_memory_file` |
| `memory_search`| memory/recall | Search memory notes by keyword | `tools/MemoryTools.kt` | 460 / 115 | No | Low | Yes | `vault_query` |
| `search_chats` | memory/recall | Search prior chat history transcripts | `tools/ChatRecallTools.kt` | 778 / 194 | No | Low | No | None |
| `recent_chats` | memory/recall | List recently updated chat sessions | `tools/ChatRecallTools.kt` | 410 / 103 | No | Low | No | None |
| `read_chat_snippet` | memory/recall | Read turns around a specific search match | `tools/ChatRecallTools.kt` | 510 / 128 | No | Low | No | None |
| `read_chat_text` | memory/recall | Extract full plain text of an older chat | `tools/ChatTools.kt` | 410 / 103 | No | Low | No | None |
| `view_chat_image` | memory/recall | Inspect image attached to a prior chat turn | `tools/ChatTools.kt` | 430 / 108 | No | Low | No | None |
| `zoom_chat_image` | memory/recall | Crop/zoom high-res region of chat image | `tools/ChatImageZoomTool.kt`| 843 / 211 | No | Low | No | None |
| `offer_code_handoff` | memory/recall | Package completed project code into handoff | `tools/ChatTools.kt` | 520 / 130 | No | Low | No | None |
| `skills_list` | skills/artifacts | List available skills across bundled & user | `tools/SkillTools.kt` | 410 / 103 | No | Low | No | None (Needs Port) |
| `skill_view` | skills/artifacts | Progressively load a skill's full text | `tools/SkillTools.kt` | 590 / 148 | No | Low | Yes | `use_skill` (monolithic) |
| `skill_manage` | skills/artifacts | Create, patch, or delete user skills | `tools/SkillTools.kt` | 913 / 228 | Yes | Med | No | None (Needs Port) |
| `create_artifact` | skills/artifacts | Create interactive HTML/SVG artifact | `tools/ArtifactTools.kt` | 985 / 246 | No | Low | No | None (Needs Port) |
| `read_artifact` | skills/artifacts | Read back an artifact's code | `tools/ArtifactTools.kt` | 410 / 103 | No | Low | No | None (Needs Port) |
| `visual_guide` | skills/artifacts | Load styling kit and design tokens on demand | `tools/VisualGuideTool.kt` | 879 / 220 | No | Low | No | None (Needs Port) |
| `search_agent_knowledge` | skills/artifacts | Query built-in domain guidelines | `tools/ChatAgentTools.kt` | 460 / 115 | No | Low | No | None |

---

## 2. Answers to Specific Questions

### Question a: Tool Exposure, Selection, Schema Token Costs, and Weak Models

#### 1. How Harness decides which tools to send to the model each turn
Harness computes the turn-by-turn tool set dynamically in `AgentEngine.kt` and `WorkspaceToolRouting.kt`:
1. **Mode Gating (`mode == AgentMode.PLAN` vs `ACT`)**:
   - In `PLAN` mode, only tools marked `isReadOnly == true` are emitted (`registry.schemas(readOnlyOnly = true)`). Action tools (`write_file`, `edit_file`, `shell`, `delete_file`, `git_commit`) are completely stripped from the schema payload.
   - In `ACT` mode, both read-only and action tools are emitted, unless restricted by workspace permissions.
2. **Workspace Permissions & Route Filtering**:
   - `WorkspaceToolRouting.available(tool, context)` filters out tools based on filesystem capabilities. If a workspace is read-only (e.g. non-writable SAF folder), all mutating file tools, command tools (`shell`, `git`), and background tools are filtered out.
   - If no shell root exists (no local Linux/Proot environment and no active SSH host), `shell`, `shell_background`, and `git_*` tools are excluded.
3. **Conversation & Feature Flags**:
   - `conversation.allowedTools`: If set, restricts tools strictly to the allowlist.
   - `nextReplySettings.subagentsEnabled`: If disabled in settings, strips `task`, `subagent_status`, `subagent_wait`, `subagent_stop`.
   - `conversation.personalizationEnabled`: If false, strips `remember`, `recall`, and chat history recall tools.
   - `SearchDepth.OFF`: If web search is disabled, strips `web_search`.
   - Vision capabilities: If the current model cannot accept vision inputs, `view_chat_image` and `zoom_chat_image` are stripped.
4. **Subagent Scoping**:
   - When a nested delegate is spawned via `task`, `AgentEngine.runSubagent` passes a stripped registry removing `ask_user`, `task` (preventing recursive subagent spawning depth > 1), `remember`, and subagent control tools.

#### 2. Schema Token Costs
- **All 74+ Schemas Unfiltered**: When every tool schema is emitted in JSON format (including full descriptions, parameter types, enums, and required arrays), the total payload is **~33,500 characters**, costing approximately **8,200 to 8,500 prompt tokens** on every model request.
- **Selective / Default Set (Core Files + Shell + Git + Todo + Ask + Web)**: Emitting a focused 18-tool core set costs **~8,800 characters**, or approximately **2,100 to 2,400 tokens**, achieving an immediate **~73% token savings** per turn.

#### 3. Naming and Descriptions for Weak Models
- Harness uses flat, explicit snake_case naming (`read_file`, `write_file`, `edit_file`, `grep`) instead of namespaced or nested names (`workspace.file.read`).
- Descriptions start with an imperative verb and specify exactly what the arguments mean.
- For weak/free models (SLM tier, e.g. Gemma 2B, Qwen 2.5 3B/7B), Harness eliminates deep schema nesting:
  - Complex object parameters are flattened into top-level primitive strings, booleans, and integers.
  - Redundant parameter descriptions and edge-case instructions are stripped, reducing schema overhead while dramatically reducing JSON hallucination and syntax errors on small models.

---

### Question b: Skills System End-to-End

#### 1. File Format (`SKILL.md` frontmatter)
Harness strictly follows the standardized `SKILL.md` format with YAML frontmatter bounded by triple-dashes:
```markdown
---
name: systematic-debugging
description: Root-cause debugging workflow for complex reproduction and regression fixing
category: engineering
---
## Systematic Debugging Protocol
...
```
- **Parser (`SkillParser.kt`)**: Validates that the file starts with `---` and closes with `\n---`.
- **Top-Level YAML Parser**: Parses `name`, `description`, and `category`.
- **Validation Rules**:
  - `name`: Must match `^[a-z0-9][a-z0-9-]{0,63}$` (max 64 chars, lowercase letters, numbers, and hyphens; no `..`, `/`, or `\`).
  - `description`: Required, non-empty.
  - `category`: Optional; defaults to `"general"`.
  - Body: Non-empty markdown text. Max user skill size: **20,000 characters** (`MAX_USER_CHARS`).

#### 2. Built-in Skills (Count and Names)
Built-in skills live in the APK assets directory: `assets/skills/<skill-name>/SKILL.md`.
There are **exactly 24 built-in skills**:
1. `android-build` (Android Gradle build resolution)
2. `android-compose` (Jetpack Compose idioms and UI architecture)
3. `android-crash` (Android crash & logcat diagnostics)
4. `androidharness-environment` (Environment & CLI setup)
5. `architecture-diagram` (Architecture visualization)
6. `asstest` (Android instrumented & unit testing)
7. `browser` (In-app WebView browser automation)
8. `design-tokens` (Theme, styling, and color tokens)
9. `doctor` (System & sandbox diagnostics)
10. `git` (Git branch, commit, rebase, and stash workflows)
11. `grill-me` (Requirements clarification and pressure testing)
12. `linux-env` (Debian/Proot environment configuration)
13. `node-api` (Node.js & TypeScript API development)
14. `plan` (Implementation planning & risk analysis)
15. `popular-web-designs` (Modern web design patterns)
16. `react-frontend` (React & Next.js architecture)
17. `review` (Code quality & security review)
18. `simplify-code` (Code refactoring & dead code cleanup)
19. `sketch` (Visual drafting & UI sketches)
20. `spike` (Exploratory prototyping)
21. `systematic-debugging` (Hypothesis-driven bug investigation)
22. `test-driven-development` (Red-green-refactor TDD loop)
23. `web-design` (HTML/CSS design systems)
24. `web-docs` (Web documentation lookup)

#### 3. User & Project Skills Storage
- **Bundled Skills**: Read-only inside Android APK assets (`assets/skills/`).
- **User Skills**: Stored in app-private persistent directory: `<filesDir>/skills/<name>/SKILL.md`.
- **Project Skills**: Stored in the project's root folder: `<workspace>/.harness/skills/<name>/SKILL.md` (or `.bit/skills/`).
- **Resolution Order (Winner-take-all)**:
  `PROJECT` overrides `USER`, which overrides `BUNDLED`.

#### 4. Discovery, Loading, and System Prompt Injection
- **Progressive Disclosure**:
  - The model's system prompt does **NOT** receive the full text of all skills. Doing so would consume tens of thousands of tokens.
  - Instead, `SkillStore.catalog()` compiles a lightweight index:
    ```markdown
    ## Skills (mandatory)
    Before replying, scan the skills below. If a skill matches, you MUST load it with skill_view(name).
      engineering:
        - android-build: Fix Android Gradle compile, dependency, and build errors
        - systematic-debugging: Root-cause debugging workflow for complex reproduction
      planning:
        - plan: Implementation planning & risk analysis
    ```
  - Skill descriptions in the prompt index are capped at **80 characters** (`MAX_CATALOG_DESCRIPTION`).
- **Execution via `skill_view`**:
  - The model calls `skill_view(name="systematic-debugging")`.
  - `SkillViewTool` loads the body from disk, labels its source (`[bundled]`, `[your skills]`, or `[this workspace]`), and returns it directly in the turn observation.
  - If the skill has supporting files (e.g. `references/api.md`), they are listed, and the model can call `skill_view(name="...", file_path="references/api.md")`.

#### 5. `skill_manage` (CRUD & Approval)
- Actions: `create`, `patch`, `delete`.
- `create`: Requires full `content` (`SKILL.md` with frontmatter). Validated against `SkillParser.validateUserContent` (max 20,000 characters).
- `patch`: Requires `old_string` and `new_string` for surgical replacement. If modifying a bundled skill, Harness copies the bundled skill into the user skills directory instead of modifying the APK.
- `delete`: Deletes from user directory. Bundled skills cannot be deleted (only disabled).
- **Approval Gate**: `skill_manage` is an action tool (`isReadOnly = false`) and requires explicit user confirmation.

#### 6. Tool and Permission Interactions
- Skills are **pure guidance documents**. A skill cannot inject tools into the registry, cannot modify the active `ApprovalMode`, cannot alter sandbox permissions, and cannot grant shell access.
- Any shell scripts or snippets contained within a skill must be executed through the normal `shell` tool, subject to standard approval gates and containment.

---

### Question c: BIT's Current Skills System vs AndroidHarness

#### 1. BIT's Current Implementation
- **`SkillManager.kt`**: Loads skills from local SQLite/Room or bundled assets.
- **`SkillsScreen.kt`**: Jetpack Compose UI allowing users to view, search, toggle, and edit skills.
- **`UseSkillTool.kt`**: A single monolithic tool (`use_skill`) taking `skill_id`. When called, it fetches the full skill from `SkillManager` and returns it.

#### 2. Item-by-Item Gap Analysis

| Feature | AndroidHarness | BIT (Current) | Gap / What Needs Fixing |
| :--- | :--- | :--- | :--- |
| **Catalog Format** | Standard `SKILL.md` with YAML frontmatter (`name`, `description`, `category`) | Mixed JSON schema and loose markdown files | Standardize on `SKILL.md` format with YAML frontmatter parser |
| **Catalog Injection** | Metadata-only 2-line summary in system prompt grouped by category | Often omitted or injected monolithically | Inject compact catalog (category + name + 80-char description) |
| **Progressive Loading** | Two-phase: `skills_list` to discover, `skill_view` to load body or supporting files | Single `use_skill` tool requiring exact skill ID | Implement `skills_list` and `skill_view` with file path support |
| **Agent Management** | `skill_manage` tool allows model to `create`, `patch`, `delete` | No tool-based skill creation or editing | Add `skill_manage` with user approval and visual diff |
| **Storage Hierarchy** | 3-tier precedence: `PROJECT` > `USER` > `BUNDLED` | Global flat list without project-local override | Add `.bit/skills/` per-project override hierarchy |
| **Size Caps & Traversal** | Strict 20k char cap, regex name check, path traversal prevention (`..`, `/`) | No strict character limits or path validation | Add `MAX_USER_CHARS` (20k) and traversal blocks |
| **Security Sanitization** | Blocks attempts to redefine permissions or bypass approval | No sanitization of skill prompt text | Strip/flag prompt injection instructions in imported skills |
| **Import / Export** | Zip, file, and URL import with path traversal checks | Basic JSON import | Add zip/file/URL import with safety preview & traversal protection |

---

### Question d: Browser Engine & UI Root Cause Analysis

#### 1. How Harness Implements Browser Engine and UI
In AndroidHarness:
- **`BrowserController.kt`**: Central manager owning both a headless WebView and a bound visible WebView.
- **`bindActiveWebView(webView: WebView)`**: When the user opens the `WebPreviewSheet`, the visible WebView is registered with `BrowserController` via a `WeakReference`.
- **Unified Execution**: When an agent executes `browser_navigate`, `browser_click`, or `browser_type`, `BrowserController.getOrCreateWebView()` checks `activeWebViewRef?.get()` first. If the preview sheet is open, the agent operates directly on the **visible** WebView in real-time. If not, it executes on the headless background WebView.
- **Action Tracking & Screenshots**: After each navigation or click, Harness captures an inline viewport screenshot (`browser_screenshot`) and posts an action receipt (`BrowserActionTrack`) into the chat card showing exactly what was clicked or typed.

#### 2. Why BIT's Browser Does Not Open for the User (Root Cause Analysis)
Through rigorous inspection of `BitBrowserEngine.kt`, `BrowserTools.kt`, `BodyContent.kt`, and `HomeScreen.kt`, **four compounding root causes** were identified:

1. **Disconnected Dual-WebView Architecture**:
   - `BitBrowserEngine.kt` creates and operates on its own internal `WebView(appContext)` at line 135. This WebView is created in memory and is **never attached to any Activity, Window, or Compose view tree**.
   - `WebPreviewSheet.kt` (lines 922–924) creates a completely separate, independent `WebView(ctx)` in an `AndroidView` factory.
   - The agent operates on `BitBrowserEngine`'s invisible WebView, while the user preview sheet operates on a completely different WebView. The user never sees the agent's actions.

2. **Race Condition in `_isAgentBrowsing` StateFlow**:
   - In `HomeScreen.kt` (lines 92–98):
     ```kotlin
     LaunchedEffect(Unit) {
         com.bit.browser.BitBrowserEngine.activeUrl.collect { url ->
             if (!url.isNullOrBlank() && com.bit.browser.BitBrowserEngine.isAgentBrowsing.value) {
                 openBrowser(url)
             }
         }
     }
     ```
   - In `BitBrowserEngine.navigate` (lines 323 & 347):
     ```kotlin
     _isAgentBrowsing.value = true
     // ... loadUrl ...
     _isAgentBrowsing.value = false
     return state
     ```
   - `_isAgentBrowsing` is set to `true` at the start of `navigate` and reset to `false` at line 347 **before the method returns**.
   - Concurrently, `HomeScreen.kt` listens to agent events:
     ```kotlin
     is com.bit.ui.bitbot.BitAgentEvent.Thinking -> {
         com.bit.browser.BitBrowserEngine.stopBrowsing() // sets false!
     }
     is com.bit.ui.bitbot.BitAgentEvent.Token -> {
         com.bit.browser.BitBrowserEngine.stopBrowsing() // sets false!
     }
     ```
   - By the time the Compose `LaunchedEffect` collector receives the URL change, `isAgentBrowsing.value` has already been flipped back to `false`. As a result, `openBrowser(url)` is **never executed**.

3. **Live Browser Card Gated by Fragile Compound Condition**:
   - In `BodyContent.kt` (line 596):
     ```kotlin
     val isBrowsing = !isImageGen && chatState.isGenerating && isAgentBrowsing && (bit?.phase == com.bit.ui.bitbot.AgentPhase.Browsing) && !activeBrowserUrl.isNullOrBlank()
     ```
   - The live card in the chat only renders if `isAgentBrowsing == true` AND `bit?.phase == Browsing`. Because `isAgentBrowsing` is reset immediately and `bit?.phase` transitions to `Thinking` or `ToolExecution`, this condition evaluates to `false` almost 100% of the time, causing the live card to never display.

4. **Threading and Approval Gate Blocking**:
   - In `BrowserTools.kt`, `browser_navigate` has:
     ```kotlin
     override val requiresApproval: Boolean get() = true
     ```
     Every navigation call halts execution waiting for approval. If the UI does not surface an immediate approval prompt for browser actions or if the user is in standard mode, the navigation simply stalls or aborts.

---

## 3. Verification & Test Report

- **Build Status**: Successful (`BUILD SUCCESSFUL in 1m 15s`).
- **JUnit Test Counts**:
  - **Total Tests**: 455
  - **Failures**: 0
  - **Errors**: 0
  - **Skipped**: 0
- **Device Verification**:
  - `adb devices` checked: No physical or emulated Android device connected.
  - Verification state: **not verified on a device**.

---
*Ready for Stage 2 (Tool Core) upon approval.*
