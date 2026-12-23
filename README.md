# RawFilm

RawFilm is an Android Camera2 RAW photography app with a real-time **OpenGL ES 3.2** film-simulation pipeline. It processes live `RAW_SENSOR` frames directly on the GPU through configurable film recipes, captures single or multi-frame aligned bursts to **JPG** or **JPG + DNG**, and includes a built-in gallery review and photo editor.

## Features

### Real-Time RAW Film Pipeline (OpenGL ES 3.2)
Live viewfinder frames and still captures share a multi-pass GLSL shader pipeline under `app/src/main/assets/pipeline/shaders/`:

1. **Linearize & Demosaic** (`pass1_linearize_demosaic.frag`) — Black/white level normalization, Bayer demosaicing, white balance gains, and camera-to-sRGB color matrix transform.
2. **Noise Reduction** (`pass1b_denoise.frag`) — Edge-preserving bilateral denoise with configurable strength (`0–10`).
3. **White Balance & Color Shift** (`pass2_wb_color_shift.frag`) — Exposure bias (EV), optional Kelvin white-balance lock, red/blue shifts, and subtle green/magenta tint.
4. **Dynamic Range Lift** (`pass3_dynamic_range.frag`) — Shadow/highlight latitude expansion (`100` / `200` / `400`).
5. **Tone Curve** (`pass4_tone_curve.frag`) — Independent highlight and shadow tone controls.
6. **Color Profile & Chroma Roll-Off** (`pass5_chroma_rolloff.frag`) — Selectable color profiles (`Classic Chrome`, `Classic Negative`, `Neutral`), saturation, and highlight chroma roll-off.
7. **Clarity & Sharpness** (`pass5b_clarity_sharpness.frag`) — Midtone micro-contrast / negative bloom and unsharp-mask edge crispness.
8. **Film Grain, Vignette & Output** (`pass6_grain_output_srgb.frag`) — Configurable grain strength/size, vignette, zebra clipping overlay, recipe strength blending, and sRGB output.

An additional **Burst Merge** shader (`pass_burst_merge.frag`) combined with `RawBurstAligner` supports motion-rejecting multi-frame stacking (`OFF / 1×`, `4×`, `6×`, `8×` frames) for cleaner shadows and reduced noise.

Each pipeline stage can also be toggled individually for debugging or A/B comparison.

### Built-In Film Recipes
Recipes are stored as JSON in `app/src/main/assets/recipes/` and support live editing, saving, resetting, copying to clipboard, and sharing as JSON:

| Recipe | Profile | Character |
|---|---|---|
| **Classic Chrome Warm** | Classic Chrome | Muted warm, soft |
| **Classic Cuban Negative** | Classic Negative | Deep amber, gritty |
| **Kodachrome 64** | Classic Chrome | Punchy reds, crisp |
| **Kodak Portra 400 v2** | Classic Chrome | Airy, warm green tones |
| **Pacific Blues** | Classic Negative | Coastal teal, high contrast |
| **Reggie's Portra** | Classic Chrome | Warm, creamy tones |

A **recipe intensity slider** (`0%–100%`) lets you blend the active look smoothly, and a **bypass toggle** previews the ungraded image on the fly.

### Camera & Manual Controls
- **Simple & Pro Modes** — Simple mode resets exposure/focus to automatic for quick shooting; Pro mode exposes full manual dials.
- **Multi-Lens Discovery** — Automatically scans available RAW-capable cameras via `RawCameraProbe` and allows lens switching.
- **Exposure & Focus Controls** — EV compensation, manual ISO, manual shutter speed, manual focus distance (diopters), tap-to-focus with optional AE/AF lock, and metering modes (`Multi-Zone`, `Center-Weighted`, `Spot`).
- **Viewfinder Assists** — Rule-of-thirds grid, live luminance histogram, highlight zebra stripes, and optional debug HUD (FPS / pipeline diagnostics).
- **Capture Formats** — Save processed **JPG** or **JPG + DNG** via `MediaStoreSaver` with EXIF metadata preserved.

### Gallery, Shot Review & Photo Editor
- **Shot Review (`ShotReviewScreen`)** — Swipeable full-screen pager with pinch-to-zoom, grid view, EXIF/recipe info overlay, and delete support.
- **Non-Destructive Re-Editing (`PhotoEditorScreen`)** — Re-open captured shots in a dedicated GLSL editor (`pass0_srgb_to_linear.frag` → film pipeline), switch recipes including **Clean RAW**, tweak individual parameters and intensity, and save the edited result.

### Settings (`SettingsScreen`)
Centralized configuration for save format, camera mode, metering mode, burst frame stacking (`1×`, `4×`, `6×`, `8×`), noise reduction level (`0–10`), viewfinder overlays (grid, histogram, zebras, debug HUD), and quick access to tweak the active recipe.

## Architecture

```text
app/src/main/
├── assets/
│   ├── pipeline/shaders/   # GLSL ES 3.2 fragment/vertex shaders
│   └── recipes/            # Built-in film recipe JSON definitions
└── java/com/example/rawfilm/
    ├── MainActivity.kt
    ├── camera/             # Camera2 RAW controller, probing, metering, histogram, color science
    ├── pipeline/           # OpenGL ES renderer, ping-pong FBOs, burst aligner, offscreen processors
    ├── recipes/            # FilmRecipe model, JSON serialization, RecipeRepository
    ├── storage/            # Background capture worker, MediaStore saver, shot model
    └── ui/                 # Jetpack Compose screens & reusable camera controls
```

## Requirements
- **Android 10 (API 29)+** (`minSdk = 29`, `compileSdk = 37`, `targetSdk = 37`)
- Camera hardware supporting **`android.hardware.camera.capability.raw`**
- **OpenGL ES 3.2** support

## Tech Stack
- **Kotlin 2.5** & **Jetpack Compose** (Material 3, Edge-to-Edge UI)
- **Camera2 API** (`RAW_SENSOR` capture & manual sensor controls)
- **OpenGL ES 3.2** / GLSL shaders
- **Kotlin Coroutines** & **StateFlow**
- **kotlinx.serialization** (JSON recipes)
- **AndroidX ExifInterface**

## Build & Run
1. Open the project in **Android Studio**.
2. Sync Gradle (requires an Android SDK with API 37 configured in `local.properties`).
3. Run on a physical Android device with RAW camera capability.

To run unit tests from the command line:

```bash
./gradlew test
```

Unit tests cover color science, manual control math, burst alignment, viewfinder geometry, recipe serialization, and capture metadata.
