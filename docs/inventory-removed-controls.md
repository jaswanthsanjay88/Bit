# UI Controls & Behaviour Inventory (Spec 1 & Spec 2)

This file records the exact status of every control modified, relocated, replaced, or removed across **Spec 1 (BIT Avatar v2)** and **Spec 2 (Agent Run Layout, Memory Vault Rewrite, Ask User, File Viewing & Git)**.

## 1. Removed or Replaced Elements (Explicitly Authorised by Specs)
| Control / Element | Prior Location | New State | Replacement / Reason |
|---|---|---|---|
| Greeting wave state (`AvatarState.Greeting`) | `BitBotAvatar.kt` / Chat greeting | Removed | Spec 1 removed the greeting animation; replaced cleanly by `Idle` breathing/blink and reactive run states. |
| Thick `+` sparkle & green blob silhouette | `BitBotAvatar.kt` & `AvatarCustomizationScreen.kt` | Replaced | Replaced by exact BIT logo pill eye & concave 4-point star inside 4 calibrated shapes (`Round`, `Squircle`, `Heart`, `Cloud`) using the Face Circle rule (`BitLogoMetrics`). |
| `"Saved to memory"` pill badge | `BodyContent.kt` / Run stream | Replaced | Replaced per P1-3 with quiet dim activity line (`Remembered · <Category>` or `Remembered N things`), clickable for diff + Undo, gated by `"Show when BIT remembers something"`. |
| Inline `"View Code →"` HTML toast / image `"Toast"` stub | `WorkspaceDetailPage.kt` | Upgraded | Replaced with `WebPreviewSheet` over `https://appassets.bit.local/ws/...` and `WorkspaceFileViewerSheet` (13 formats + zoom/pan/swipe/Media3/PDF/CSV/Archive/Font/Hex). |
| Legacy raw `TextDecoration.Underline` on completed To-dos | `RunStream.kt`, `TodoChecklistCard.kt`, `ClaudeTodoCard.kt`, `TaskListView.kt`, `MarkdownText.kt` | Fixed | Replaced with animated 180 ms left-to-right optical strike + `TextDecoration.LineThrough` (`AnimatedStrikeText`). |

## 2. Retained & Relocated Controls (Zero Feature Loss)
- **Avatar customization (`AvatarCustomizationScreen.kt`)**: Retains Enable toggle (`BitSwitch`), Shape selector (4 shapes), Accent palette picker, Speed/Expressiveness sliders, Live state tester chips, Reduced Motion toggle (`BitSwitch`), and Rive status badge (`AvatarRendererMode`), all inside a scrollable Apple-style grouped sheet/page.
- **Memory Vault (`MemoryVaultScreen.kt`, `MemoryVaultV2Panel.kt`)**: Retains Global `Memory` toggle, Category counts (`What BIT knows`), Recent items + Undo on latest + `See all`, Notes & Docs `Library` browser, `Privacy` controls (Biometric Lock, Sensitive Info consent, `"Show when BIT remembers something"`), Import/Export JSON + Backup/Restore (`Manage`), `Forget everything`, `"X bytes"` footer, and pinned bottom search pill.
- **Settings (`SettingsScreen.kt`, `AppearanceSettingsScreen.kt`, `ProvidersTab.kt`, `SettingsScreenHelpers.kt`)**: All controls preserved with fixed `verticalScroll`, `navigationBarsPadding()`, and `imePadding()` clearance.
- **Agent Run Stream (`RunStream.kt`, `FilesPage.kt`, `AskUserDockedPanel.kt`)**: Retains Thinking card, Sub-agent cards, Changes card (`<= 5` rows + `"Show full"`), Live edit diff preview (`<= 8` lines / `168 dp`), Referenced snippet cards with `32 dp` gutter, and `AskUserDockedPanel` above the composer (55% max height, Skip, Other input, collapsing to `"Asked N questions"` after completion).
- **Workspace (`WorkspaceDetailPage.kt`, `WorkspaceGitTab.kt`, `WorkspaceFileViewerSheet.kt`)**: Retains Environment & Rootfs tab and Files tab (enhanced with search, Coil thumbnails, category icons, Git badges, SAF export, Share, Open externally) plus new native JGit `Git` tab.

## Round 3 Cleanup

| Control | Removed from | Exact single replacement | Notes |
| --- | --- | --- | --- |
| Chats & History | Chat top bar overflow (`...`) | Left sidebar (`HomeDrawerScreen`) | Swipe-right or top-left drawer button |
| New Conversation | Chat top bar overflow (`...`) | Left sidebar & top bar `+` button | Single new chat entry point |
| Switch project | Chat top bar overflow (`...`) | Composer project chip & `"Open a project"` shortcut when overflow project items disabled | Also reachable from sidebar Projects section |
| Mode indicator / Plan mode | Chat top bar overflow (`...`) | Composer `+` sheet (`AddAttachmentBottomSheet` -> `Mode`) | Supports Build & Plan |
| Dual planning | Chat top bar overflow (`...`) | Composer `+` sheet (`AddAttachmentBottomSheet` -> `Dual planning`) | Preserved per-chat |
| Private chat (no memory) | Chat top bar overflow (`...`) | Composer `+` sheet (`AddAttachmentBottomSheet` -> `Private chat (no memory)`) | Zero memory writes |
| Thinking | Chat top bar overflow (`...`) | Composer `+` sheet (`AddAttachmentBottomSheet` -> `Reasoning`) | Toggle switch |
| Permission | Chat top bar overflow (`...`) | Composer `+` sheet (`AddAttachmentBottomSheet` -> `Permission`) | Opens `ApprovalModePickerDialog` |
| Model Store | Chat top bar overflow (`...`) | Left sidebar (`Model Store`) & model chip | Single global location |
| Memory Vault | Chat top bar overflow (`...`) | Left sidebar (`Memory Vault`) & Settings -> Memory (`Memory files`) | Single memory browser |
| Settings | Chat top bar overflow (`...`) | Left sidebar (`Settings`) | Header avatar also deep-links to Settings -> Appearance |
| Assistant `Regenerate` button | Inline `MessageActionRow` | Assistant message long-press sheet (`MessageActionBottomSheet`) | Declutters message footer |
| Assistant `Speak` / `Read aloud` button | Inline `MessageActionRow` | Assistant message long-press sheet (`MessageActionBottomSheet`) | Plays/stops TTS from sheet |
| Bottom `BitStreamStatusRow` | Chat stream bottom footer | Inline 24 dp avatar at start of currently running `RunStreamRow` step | Avoids double agent status chrome |
| Automation `"Open chat"` button | Automation schedule rows / history | Tap automation row opens latest run chat; `"Runs"` sheet lists earlier run chats | Automations screen focuses on schedule management |
| Operating mode segmented switcher | Settings top block, composer bar & `+` attachment sheet | Settings -> `AI & Models` -> `Operating mode` sub-page | Keeps Operating mode cleanly in Settings; Offline mode switches chat strictly into pure local chatbot mode without agent tools |
| Show site icons toggle | Settings dashboard top section | Settings -> `System & Appearance` -> `Appearance and theming` -> `Show site icons` | Enabled by default |
