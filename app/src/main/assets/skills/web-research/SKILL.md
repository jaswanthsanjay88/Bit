---
name: web-research
description: Search live web documentation, retrieve web page text, and cross-reference authoritative sources.
category: research
---

# Web Research & Temporal Fact Retrieval Guide

## When to Use
- Querying up-to-date documentation, API references, library versions, and change logs.
- Answering queries about live or temporal events (news, current prices, today's date, release notes).
- Fetching full web page content, API specs, or RFC documents via `web_fetch`.
- Verifying deprecation notices and migration paths for newer library versions.

## When NOT to Use
- Answering queries completely covered by local workspace source code (use `grep` or `read_file` instead).
- Accessing credentialed or authenticated private web pages without user authorization.

## Step-by-Step Procedure
1. **Search Query Formulation**:
   - Create focused search query with essential technical keywords and year/version (e.g. `Android Gradle Plugin 8.7 release notes 2026`).
2. **Execute Web Search**:
   - Call `web_search` with the formulated query.
   - Inspect the returned snippets, titles, dates, and authoritative source URLs.
3. **Deep Retrieval (If Required)**:
   - For detailed API specs, code snippets, or long articles, call `web_fetch` on the best URL.
   - Extract relevant facts, signatures, or code examples.
4. **Synthesis & Attribution**:
   - Synthesize concise answer directly addressing the user request.
   - Include citations with full URLs and published dates for all external facts.

## Exact Commands for this Environment
- Tools to use:
  - `web_search`: Query DuckDuckGo / SearXNG / live web search engine.
  - `web_fetch`: Fetch and parse HTML/Markdown text of a specific URL.
  - `get_time`: Verify current device date/time for temporal grounding.
- Approval implications:
  - Web search and fetch operations are read-only network queries and execute without blocking user approval.

## Common Failure Modes & Fixes
- **No Results Found**: Broaden query by removing overly specific punctuation or version suffixes.
- **Paywalled / Blocked Site**: Select an alternative primary or official documentation mirror.
- **Hallucinated URLs**: Never invent URLs from memory. Only cite URLs explicitly returned by `web_search` or `web_fetch`.

## Verification Checklist
- [ ] At least one authoritative source consulted via `web_search` or `web_fetch`.
- [ ] Stated facts match the retrieved source text.
- [ ] Source links and dates cited in the response.
