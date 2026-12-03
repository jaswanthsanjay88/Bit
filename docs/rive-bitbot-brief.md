# Rive Asset Design Brief: BIT Bot (`bitbot.riv`)

Drop `bitbot.riv` into `app/src/main/res/raw/bitbot.riv`. BIT automatically detects the asset at runtime and switches `AvatarRendererMode.AUTO` to `RiveAvatarRenderer` with no code changes.

## 1. Artboard & Dimensions
- **Artboard name:** `BitBot`
- **Size:** `512 x 512` px (square, centered)
- **Authoring frame rate:** `60 fps` (runtime drives 60/90/120 Hz smoothly via interpolators)

## 2. Layer Stack (Bottom to Top)
1. `body` — Single vector path with **4 morph targets / keys built with the exact same vertex count (8 cubic vertices)**:
   - `0` = `Round` (circle, `diameter = 1.0 W`, center `(0.5, 0.5)`)
   - `1` = `Squircle` (corner radius `0.34 W`, `60%` corner smoothing, center `(0.5, 0.5)`)
   - `2` = `Heart` (symmetric heart, softened tip `0.04`, cleft `(0.50, 0.18)`)
   - `3` = `Cloud` (puffy 3-lobe cloud over a wide rounded base `0.10..0.90 x 0.56..0.86`, top lobe `(0.47, 0.42) r=0.27`, left `(0.25, 0.60) r=0.17`, right `(0.74, 0.56) r=0.20`)
   - **No outer stroke.** Flat fill bound via Data Binding.
2. `shade` — Clipped inside `body`:
   - Soft vertical gradient overlay (subtle highlight top -> `6–10%` darker bottom).
   - Faint `1 dp` inner top edge highlight.
   - Rising neutral shading fill driven by `progress` (`0f..1f`) during active work (`Thinking`, `Downloading`).
3. `face` — Anchored strictly to each shape's **Face Circle** (`W = 512 px`):
   - `Round`: center `(256, 256)`, `D = 512`
   - `Squircle`: center `(256, 256)`, `D = 430.08` (`0.84 W`)
   - `Heart`: center `(256, 215.04)`, `D = 337.92` (`0.66 W`)
   - `Cloud`: center `(256, 291.84)`, `D = 296.96` (`0.58 W`)
   - Inside the face circle (`origin = top-left of face circle`):
     - **Pill eye:** stadium (`cornerRadius = width / 2`), center `(0.2503 D, 0.4995 D)`, `width = 0.1456 D`, `height = 0.3918 D` (with `CornerRadius` + height/width animated for blinks, squints, success arc, error flat dash, stalled wide oval).
     - **Star eye:** sharp 4-point concave cubic star centered at `(0.6156 D, 0.4995 D)`, `radius = 0.2068 D`, cubic Bezier control offsets `(±0.056, ±0.455)` per quadrant. Vertices animate cleanly to arc / flat dash / wide oval / dot.
4. `badge` — Top-left shoulder circle (`28%` of body width):
   - Hidden when `state == 0` (`Idle`) or `1` (`Waking`).
   - Blue dot (`Thinking` shows 3 animated typing dots; `Reading`, `Searching`, `Writing`, `Running`, `Downloading` show solid blue dot).
   - Amber dot (`Waiting` steady, `Stalled` slow pulse).
   - Green dot (`Success`, pops `scale 0 -> 1.2 -> 1.0` with check glyph).
   - Red dot (`Error`).
5. `props` — Download box morph + bobbing arrow (`state == 11`, `Downloading`). **No waving hand / greeting prop.**

## 3. Data Binding & ViewModel
- **ViewModel name:** `BitBotViewModel`
  - `bodyColor` (Color property bound directly to `body` fill)
  - `eyeColor` (Color property bound to `pill`, `star`, and `props` ink; defaults to `#101113` or `#FFFFFF` by WCAG `>= 4.5:1` contrast)

## 4. State Machine `Run`
| Input | Type | Range / Values | Purpose |
|---|---|---|---|
| `state` | Number | `0..11` | `0=Idle, 1=Waking, 2=Thinking, 3=Reading, 4=Searching, 5=Writing, 6=Running, 7=Waiting, 8=Success, 9=Error, 10=Stalled, 11=Downloading` |
| `shape` | Number | `0..3` | `0=Round, 1=Squircle, 2=Heart, 3=Cloud` |
| `progress` | Number | `0..1` | Drives rising neutral shading fill & download progress |
| `reduced` | Boolean | `true / false` | Disables Idle breathing, blinks, and continuous loops when Motion is Reduced |
| `blink` | Trigger | — | Optional manual blink trigger |
| `pop` | Trigger | — | Fires one-shot `Success` bounce + badge pop (`8->0`) |

## 5. Motion & Craft Rules
- Transitions: `180–280 ms` with ease-out; mix blends between all states (no hard cuts).
- Anticipation & settle: `3%` squash for `80–100 ms` before major state shifts, `8–12%` overshoot, smooth settle.
- Secondary motion: eyes lead body by `2–3` frames; star lags pill by `1–2` frames.
- Asymmetric blink: `80 ms` close, `140 ms` open; never fire mid-transition.
- Idle loop: gentle breathing (`1.0 -> 1.015` over `3.2 s`) + subtle eye drift; never a frozen frame unless `reduced == true` (in chat headers the static `28 dp` avatar runs a calm `6–8 s` blink only).
- Placement: static `28 dp` avatar + `8 dp` presence dot lives in the chat header; `24 dp` animated avatar sits inline only beside the active running step (`150 ms` fade).
- `Success` (`8`) and `Error` (`9`) play one-shot accents and transition cleanly back to `Idle` if `state` resets to `0`.

## 6. Authoring Checklist
- [ ] Artboard named `BitBot` (`512x512`) and State Machine named `Run`.
- [ ] All 4 `body` shapes have identical vertex count and zero stroke outline.
- [ ] Logo face matches exact ratios inside each shape's Face Circle.
- [ ] All 12 `state` values (`0..11`), `shape` (`0..3`), `progress`, `reduced`, `blink`, `pop` verified in Rive Preview.
- [ ] Data-bound `bodyColor` / `eyeColor` tested across dark & light shades.
- [ ] Export `.riv` to `app/src/main/res/raw/bitbot.riv`.
