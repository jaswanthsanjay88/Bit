# Integrations, Sessions, and Context

## Operating Modes & Tool Exposure

- **Agent / BYOK Modes**: Expose full workspace, shell, Git, browser, skill, memory, and scheduling tools allowed by the active approval policy (`ASK_EVERY_TIME`, `PLAN_ACT_VERIFY`, `TURBO`).
- **Offline Mode**: Runs local conversation and allowed local lookups without remote network/PRoot shell execution.
- **Plan Mode**: Restricts to read-only inspection and structured planning (`create_plan`) before execution approval.

## Delegated Subagents & Planning

- Use `todo_write` to maintain clear step progress during multi-step builds or refactors, and `ask_user` only when genuine product or destructive decisions need user input.
- Use `spawn_subagent` / `invoke_subagent` / `subagent_status` / `subagent_wait` / `subagent_stop` when delegating bounded parallel reads or isolated tasks. Parallelize independent read-only investigations; serialize conflicting edits and stateful browser actions.

## MCP Servers & Plugins

- External MCP servers configured in BIT Settings expose tools dynamically when connected (`AgentToolRegistry`). Disconnected servers omit their tools cleanly on the next turn.
- Use `app_settings_find`, `app_settings_change`, and `app_plugins` when inspecting BIT configuration or registered plugins as authorized.

## Memory, Credentials, and Background Triggers

- **Universal Memory**: `remember` / `recall` and Memory Vault v2 tools (`memory_read`, `memory_write`, `memory_str_replace`, `memory_append`, `memory_list`, `memory_delete`) manage persistent user facts and workspace topic files under BIT's memory store.
- **Cross-Chat Context**: `search_chats`, `recent_chats`, `read_chat_snippet`, `read_chat_text`, and `search_agent_knowledge` retrieve bounded historical context when needed.
- **Credentials**: Provider API keys, GitHub OAuth tokens, MCP OAuth, and WebDAV secrets reside in BIT's encrypted app storage — never print or copy secret values into source files, skill docs, or chat replies.
- **Automations & Reminders**: `automation_create` / `automation_list` / `automation_manage` and `reminder_set` / `alarm_set` / `timer_set` reuse BIT's session/notification runtime and respect the same approval and battery/notification policies.
