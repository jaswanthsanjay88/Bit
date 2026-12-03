# Cursor Mobile Composer Reference Measurements

## Source & Baseline

- **Pixlpin ID:** `01M4GKPH93BC9Q89JEG0GC3EPT` (`cursor`, App Store URL `https://apps.apple.com/us/app/cursor/id6767085653?uo=4`)
- **Saved Assets (`docs/reference/cursor/`):**
  - `01_cursor_home_pill.webp` (`600 x 1299`, collapsed home pill `"Plan, ask, build..."`)
  - `02_cursor_gallery_1.webp` (`600 x 1299`, expanded card with drag handle, context chip, multi-line text, model row, dimmed background, keyboard up)
  - `03_cursor_gallery_2.webp` (`600 x 1299`, image annotation bar)
  - `04_cursor_gallery_3.webp` (`600 x 1299`, running/chat collapsed follow-up pill `"Follow up..."`)
  - `05_cursor_gallery_4.webp` (`600 x 1299`, lock-screen live activity notifications)
  - `06_cursor_gallery_5.webp` (`600 x 1299`, PR merge review screen)
- **Motion / Video Availability:** `video: null` in Pixlpin for `01M4GKPH93BC9Q89JEG0GC3EPT` (only 6 static high-resolution screens were indexed).
- **Scale Mapping Baseline:** Inner iPhone viewport width in `01_`, `02_`, `04_` is **`442 px` / `441 px`** (`x = [79..520]`), mapped to a **`390 dp`** logical width (`0.8824–0.8844 dp/px`), rounded to the nearest **`2 dp`**.

## Pixel-to-dp Measurements & Spec Comparison

| Element | Reference Screen | Measured (px) | Scaled (`390 dp`, nearest `2 dp`) | `BIT_COMPOSER_SPEC` Value | Difference & Applied Value |
|---|---|---:|---:|---:|---|
| Collapsed pill height | `01_`, `04_` | `61–62 px` | **`54 dp`** (`53.8–54.7 dp`) | `56 dp` | `-2 dp`; updated to **`54.dp`** (`minHeight`) |
| Collapsed pill corner radius | `01_`, `04_` | `30.5 px` (half height) | **`28 dp`** (full pill) | Full-rounded | Match (`27.dp` / `CircleShape`) |
| Collapsed pill side margins | `01_` | `11–12 px` | **`10 dp`** (`9.7–10.6 dp`) | `12 dp` | `-2 dp`; updated `HorizontalInset` to **`10.dp`** |
| Pill bottom margin above nav/home inset | `01_` | `14 px` above home indicator (`53 px` to screen bottom) | **`12 dp`** (`12.8 dp`) | `12 dp` | Match (**`12.dp`**) |
| Expanded card corner radius | `02_` | `21 px` circular tangent (~`24–26 px` squircle) | **`24 dp`** (18.6–24 dp) | `30 dp` | `-6 dp`; updated `ExpandedCornerRadius` to **`24.dp`** |
| Expanded card side margins | `02_` | `11–12 px` (`91-80`, `520-508`) | **`10 dp`** (`9.7–10.6 dp`) | `12 dp` | `-2 dp`; updated to **`10.dp`** |
| Expanded card horizontal inner padding | `02_` | `17–18 px` (`L+17..18`) | **`16 dp`** (`15.0–15.9 dp`) | `14–16 dp` | Match (**`16.dp`**) |
| Drag handle size & top offset | `02_` | `40 x 6 px`, `8 px` from top edge | **`36 x 6 dp`** (`35.4 x 5.3 dp`), **`8 dp`** top | `36 x 5 dp`, `8 dp` | Match (`36.dp x 5.dp`, `8.dp` top) |
| Circular action buttons (`+`, `mic`, `action`) | `01_`, `02_`, `04_` | `36–37 px` (`x=[103..139]`, `y=[1121..1156]`) | **`32 dp`** (`31.8–32.6 dp`) | `36 dp` | `-4 dp`; updated visual circle to **`32.dp`** inside `48.dp` touch box |
| Icon glyph inside circle buttons | `01_`, `02_` | `17 px` (`1131..1147`) | **`16 dp`** (`15.0 dp`) | `18 dp` | `-2 dp`; updated to **`16.dp`** |
| Spacing between `+` button and text | `01_` | `9–11 px` | **`8 dp`** | `8–10 dp` | Match (**`8.dp`**) |
| Card bottom -> keyboard top gap | `02_` | `12 px` (`y=857..869`) | **`10 dp`** (`10.6 dp`) | `12 dp` | `-2 dp`; updated `BottomInset` above IME to **`10.dp`** |
| Scrim darkness | `02_` vs `01_` | `lum 246 -> 149` (`RGB 149,149,149`) | **~`0.39` alpha** | `0.25f` | `+0.13` darker; updated `SCRIM_TARGET_ALPHA` to **`0.38f`** |
| Body / placeholder text size | `01_`, `02_` | `15 px` bounding box, `23 px` line pitch (~`4.1%` of `442 px` width) | **`16 sp`** (`bodyLarge`) | `bodyLarge` (`16 sp`) | Match (**`MaterialTheme.typography.bodyLarge`**) |
