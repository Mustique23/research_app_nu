# POFSensorApp — Modules 1 & 2

Portable Optical Fiber Biosensor Interrogation App for Samsung A16 / Android 14.
This drop delivers the project scaffolding (Module 1) and the ROI Setup screen (Module 2).

## What's in this drop

**Module 1 — Scaffolding**

- 100% Kotlin + 100% Jetpack Compose. Zero XML layouts.
- Kotlin DSL Gradle build with a version catalog (`gradle/libs.versions.toml`).
- Navigation Compose with four top-level routes: `MainMenu`, `RoiSetup`, `Capture`, `Sessions`, `Analysis`. The last three are placeholder screens wired into the nav graph for Modules 3–5.
- Android 14 manifest with all required permissions from v2.1 spec §2.4, including `FOREGROUND_SERVICE_CAMERA` and `MANAGE_EXTERNAL_STORAGE` (the researcher-approved path for public Documents management).
- Dark "lab" Material 3 theme; dedicated colors for the ROI overlay.

**Module 2 — ROI Setup**

- Live rear-camera preview via Camera2 on a dedicated `HandlerThread`.
- **Torch ON continuously** while the preview is active (v2.1 §3.3 rule 2).
- All **locked scientific parameters** applied to both preview and still capture (v2.1 §2.5, §4.4): ISO 800, 20 ms exposure, AE OFF, AWB OFF/locked, noise reduction OFF, edge OFF, shading OFF, stabilization OFF.
- "Capture Reference Frame" button freezes one JPEG captured at the locked settings; the researcher then draws a **draggable / resizable ROI** on the frozen image with center crosshair and scrim-dimmed outside area.
- "Save Baseline" persists both:
    1. `Documents/POFSensorApp/config/reference_frame.jpg` + `roi_config.json` (researcher-visible source of truth).
    2. An in-app DataStore cache mirror so the capture service can read ROI without disk I/O.
- Handles both `CAMERA` runtime permission and `MANAGE_EXTERNAL_STORAGE` (per-app "All files access") flows.

## Project layout

```
POFSensorApp/
├── build.gradle.kts            # Root build (plugins only)
├── settings.gradle.kts         # Modules + repositories
├── gradle.properties           # JVM/KAPT flags
├── gradle/libs.versions.toml   # Single source of truth for versions
├── gradle/wrapper/             # Wrapper scripts + gradle-wrapper.jar (8.9)
├── gradlew, gradlew.bat        # Wrapper entrypoints
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/                # Strings, colors, themes (no layouts)
        └── java/com/pofsensor/app/
            ├── MainActivity.kt
            ├── POFSensorApplication.kt
            ├── camera/
            │   ├── CameraController.kt           # Camera2 wrapper
            │   └── CameraScientificDefaults.kt   # ISO / exposure / torch warm-up
            ├── data/
            │   ├── RoiRect.kt                    # Matches v2.1 §6.1 exactly
            │   └── RoiConfig.kt                  # On-disk ROI descriptor
            ├── storage/
            │   ├── StorageLocations.kt           # Documents/POFSensorApp paths
            │   └── RoiRepository.kt              # Baseline persistence (disk + DataStore)
            ├── ui/
            │   ├── theme/                        # Color.kt, Type.kt, Theme.kt
            │   ├── navigation/                   # Routes + NavHost
            │   ├── components/
            │   │   ├── CameraPreviewSurface.kt   # SurfaceView wrapper
            │   │   ├── RoiOverlay.kt             # Draggable/resizable rectangle
            │   │   └── RoiCoordinateMapper.kt    # View px ↔ sensor px
            │   └── screens/
            │       ├── MainMenuScreen.kt
            │       ├── RoiSetupScreen.kt
            │       ├── RoiSetupViewModel.kt
            │       └── PlaceholderScreens.kt     # Capture / Sessions / Analysis stubs
            └── util/
                ├── Logging.kt                    # POF/ tag prefix
                └── PermissionsHelper.kt          # All-files access intent
```

## Build & run

1. **Android Studio Koala (2024.1.2) or newer** is recommended — the build uses AGP 8.5 + Kotlin 2.0 (Compose Compiler Gradle Plugin).
2. Open the `POFSensorApp/` directory in Android Studio.
3. First-time Gradle sync will download:
    - Gradle 8.9 (via wrapper)
    - AGP, Kotlin, Compose BOM dependencies
4. Plug in the Samsung A16 (Developer Mode + USB debugging on).
5. Run the `app` configuration.

On first launch:

- Grant **Camera** permission (standard runtime dialog).
- Grant **All files access** for `POFSensorApp` in Settings (tap the button from the ROI setup screen — it opens directly to the right page).
- Tap **ROI Setup** from the main menu.
- Align the fiber in the 3D-printed holder until the light spot is centered, then tap **Capture Reference Frame** → adjust the rectangle → **Save Baseline**.

## Notes for the upcoming modules

- Module 3 (`MakePhotoScreen` + `BurstCaptureService`) will read the ROI config via `RoiRepository.roiConfigFlow` and copy `config.roi` into each new `session_config.json` (spec §4.6).
- Module 4 (`SessionSelectorScreen`) will enumerate immediate subfolders of `Documents/POFSensorApp/` (spec §5.4).
- Module 5 (Scientific Analysis Engine) will mirror the MATLAB pipeline from `calib_app.m` — please provide that script whenever available so the translation is literal (§7).

## Design choices worth calling out

- **SurfaceView over PreviewView / TextureView** — zero-copy, lower power, predictable sensor↔view mapping. No CameraX dependency.
- **Dedicated `HandlerThread` for Camera2** — matches v2.1 §4.2 ("as in the working legacy app described by the mentor"). When `BurstCaptureService` lands, it will reuse the same threading pattern.
- **ROI state hoisted to the screen level** — the Save button reads the latest view-pixel Rect and maps it to sensor pixels at tap time, avoiding any side-channel state between composables.
- **`rememberUpdatedState` for the drag handler** — `pointerInput` captures closures when its keys change, so we keep live refs to the current rect/size/callback to avoid stale state during long drag gestures.
- **JPEG q=95 on capture + q=95 on reference frame save** — matches the quality most Android OEMs use for scientific-grade capture and keeps ROI sampling pixel-accurate.
