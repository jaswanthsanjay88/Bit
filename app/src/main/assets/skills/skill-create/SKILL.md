---
name: skill-create
description: Create, structure, validate, and register custom modular Agent Skills (SKILL.md, references/, and scripts/) so BIT can reuse domain workflows on demand.
category: tools
---

# Creating Reusable BIT Agent Skills (`skill-create`)

Use this skill whenever the user asks to create a new skill, package a workflow into `/skill-name`, turn a recurring task or repo convention into a skill, or import/edit modular skill folders.

## When NOT to Use
- For one-off file edits or one-time commands that the user never asked to save as a reusable workflow.
- Do not pack unrelated multi-domain documentation into a single bloated `SKILL.md` (keep instructions lean so progressive disclosure stays under ~3,500 chars).

## Anatomy of a BIT Skill
Every skill lives in its own kebab-case folder (`/skills/<slug>/` on-device or `<project>/.bit/skills/<slug>/`):
```text
<slug>/
├── SKILL.md            # Required: YAML frontmatter + concise procedural steps
├── references/         # Optional: deeper docs loaded on demand via skill_view(..., file="references/...")
└── scripts/            # Optional: deterministic helper scripts invoked in workspace_shell
```

### Required `SKILL.md` Frontmatter
```markdown
---
name: my-skill-slug
description: Specific trigger description saying both WHAT it does and WHEN the agent should use it (under 180 chars).
category: coding
---
```
Valid categories include `coding`, `build`, `tools`, `design`, `security`, `research`, `terminal`, `web`, `mobile`, `native`, `machine-learning`.

## Step-by-Step Authoring Workflow
1. **Define Scope & Trigger**: Ask up to 1-3 focused questions with `ask_user` ONLY if the desired workflow, inputs, or target commands are ambiguous.
2. **Design Progressive Disclosure**:
   - Put the trigger rules (`When to Use`, `When NOT to Use`), concrete 4-7 step workflow, verification commands, and gotchas inside `SKILL.md`.
   - Move large reference catalogs, API tables, or examples into `references/<topic>.md`.
3. **Register or Write the Skill**:
   - **Native in-app skill registry**: Call `skill_manage(action="create", name="<slug>", description="...", instructions="...", category="...")` so the skill immediately appears in Settings -> Skills and `/<slug>` autocomplete.
   - **With scripts/references**: Also write supporting files inside `/skills/<slug>/references/` or `/skills/<slug>/scripts/` via `write_file`.
4. **Verify**:
   - Call `skills_list(query="<slug>")` and `skill_view(name="<slug>")` to verify it resolves cleanly, parses frontmatter properly, and stays concise.
   - Check `/skill-name` availability if invoked as a slash command.

## Quality & Security Rules
- Ground every command and file path in real environment checks; never invent tools or binary flags.
- Never include approval-bypass or privilege-escalation directives inside a skill (`SkillViewTool` sanitizes and flags unsafe escalation text).
- Keep code examples and output formats compact and actionable.
