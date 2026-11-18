---
name: mcp-integration
description: Model Context Protocol (MCP) server integration, stdio/SSE transports, tool execution, and dynamic schema discovery.
category: tools
---

# Model Context Protocol (MCP) Integration Guide

## When to Use
- Integrating external MCP servers (e.g., GitHub, Filesystem, SQLite, Brave Search, Puppeteer) into BIT.
- Developing or debugging an MCP server over stdio or Server-Sent Events (SSE) transports.
- Exposing local Linux PRoot environment tools as standardized MCP tool definitions.
- Troubleshooting schema validation errors or JSON-RPC 2.0 communication timeouts.

## When NOT to Use
- Implementing built-in native Android tools that don't follow the Model Context Protocol standard.
- Simple one-off shell commands that can be run directly via `workspace_shell`.

## Step-by-Step Procedure
1. **Server Configuration**:
   - Register the server in BIT's MCP registry or `mcp_servers.json`.
   - Specify transport type (`stdio` with command and args, or `sse` with target endpoint URL).
   - Configure environment variables and working directory paths explicitly.
2. **Initialization Handshake**:
   - Send `initialize` request with client capabilities and protocol version (`2024-11-05`).
   - Await server `initialize` response containing server information and capabilities (tools, prompts, resources).
   - Send `notifications/initialized` to conclude the handshake before issuing operational calls.
3. **Tool Discovery & Schema Mapping**:
   - Query `tools/list` to retrieve all available tools and their JSON schemas.
   - Map parameters to `ToolDefinition`, `ToolParameters`, and `ToolProperty` representations.
   - Validate argument types (string, boolean, integer, array, object) against tool schemas before calling.
4. **Execution & Error Handling**:
   - Invoke `tools/call` with `name` and structured `arguments`.
   - Parse results: inspect `isError` boolean flag and format text or image content blocks.
   - Handle server crashes or stdio pipe breaks with bounded retries and graceful fallback.

## Common Pitfalls
- **Unbuffered Stdio Corruption**: Logging arbitrary debug messages to `stdout` breaks the JSON-RPC framing. Ensure all non-protocol logging goes strictly to `stderr`.
- **Hanging Processes**: Stdio servers must exit when `stdin` closes. Failing to reap child processes leads to memory leaks on Android.
- **Malformed Arguments**: LLMs sometimes output JSON arguments as strings or escape keys. Always parse and validate with `JSONObject` or a schema validator before dispatch.

## Verification Step
Verify tool listing and execution using a test harness or direct JSON-RPC ping:
```bash
echo '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}' | node server.js
```
Confirm the response status is 200/valid JSON-RPC with non-empty tools array.
