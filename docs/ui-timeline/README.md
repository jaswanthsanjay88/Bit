# UI Timeline Verification & Replay Harness

## Objective
Ensure the live agent run in BIT reads strictly like AndroidHarness:
- **Strictly chronological**: Newest items at the bottom.
- **Zero stale chrome**: No stopped chips or action bars lingering above resumed content.
- **No duplicated narration**: Repetitive continuation intros collapse automatically.
- **Stable anchoring & follow**: Newest segment bottom edge stays within 24dp of list bottom while following; first line of streaming response never jumps upward.

---

## Artifact Inventory (`docs/ui-timeline/`)

| Artifact | Description |
|---|---|
| `contract.md` | Formal specification of invariants I1 through I6 with pass/fail definitions. |
| `diagnosis.md` | Root cause analysis with exact millisecond timestamps and UIAutomator $(x, y)$ coordinates. |
| `bit_events.jsonl` | Captured raw model chunk, tool execution, and lifecycle events from live run. |
| `raw_model_output.txt` | Raw model text log proving duplicate intros originated in model retry prompts. |
| `screenrecord_raw.mp4` | 60-second baseline recording of live run demonstrating bugs a–e. |
| `uiautomator_timeline_raw.csv` | 4 Hz UIAutomator bounding box dump of the raw run. |
| `screenrecord_replay.mp4` | Replay recording with fixes applied. |
| `uiautomator_timeline_replay.csv` | 4 Hz UIAutomator bounding box dump of the replay run. |
| `final_report.md` | Acceptance report comparing BIT vs AndroidHarness, invariant scorecard, and benchmark numbers. |

---

## How to Reproduce

### 1. Build and Install App
```powershell
# In project root (E:/BIT)
.\gradlew.bat :app:installDebug
```

### 2. Run Invariant Property Tests & Unit Tests
```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.bit.agent.harness.event.*"
```

### 3. Replay Run via UI or Intent
- Open BIT on the phone.
- Tap the top-right 3-dot overflow menu in the TopBar.
- Tap **Replay run (Original)** (or **Replay run (Fast)** for 0ms execution).

Alternatively, trigger automated capture & verification:
```powershell
python scripts/capture_replay_and_verify.py
```

### 4. Verify Across Device Configurations
```powershell
# Config 1: Small screen
adb shell wm size 720x1600
python scripts/capture_replay_and_verify.py
adb shell wm size reset

# Config 2: Large font scale (1.5x)
adb shell settings put system font_scale 1.5
python scripts/capture_replay_and_verify.py
adb shell settings put system font_scale 1.0

# Config 3: Landscape orientation
adb shell settings put system user_rotation 1
python scripts/capture_replay_and_verify.py
adb shell settings put system user_rotation 0
```

### 5. Verify Invariant Results from CSV
```powershell
python scripts/capture_replay_and_verify.py --verify-only
```
