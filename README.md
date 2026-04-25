# POFSensorApp — Portable Optical Fiber Biosensor App

Portable Optical Fiber Biosensor Interrogation App for Samsung A16 / Android 14.
This project implements a complete pipeline from hardware-locked camera capture to scientific data analysis.

## Features

### Module 1 — Scaffolding
- 100% Kotlin + Jetpack Compose.
- Kotlin DSL Gradle build with Version Catalog.
- Material 3 Dark "Lab" theme.

### Module 2 — ROI Setup
- **Locked Scientific Parameters**: ISO 800, 20ms exposure, AE/AWB/AF Locked, Noise Reduction & Processing OFF.
- **Continuous Torch**: Forced ON during preview and capture for stable illumination.
- **Draggable ROI**: Researcher-defined region of interest for pixel sampling.
- **Persistence**: ROI configuration saved to `Documents/POFSensorApp/config/roi_config.json`.

### Module 3 — Burst Capture
- **High-Speed Acquisition**: Automated burst capture of JPEG frames (q=95).
- **Session Management**: Each run creates a timestamped folder with a `session_config.json` mirroring the baseline ROI.
- **Foreground Service**: Ensures capture continues even if the screen is dimmed.

### Module 4 — Session Management
- **Local & External Import**: Scan `Documents/POFSensorApp` or import folders from phone storage via `ActivityResultContracts.OpenDocumentTree`.
- **Session Selection**: Mark folders for analysis; designate a specific session as the Baseline ($I_0$).

### Module 5 — Scientific Analysis Engine
- **Literal MATLAB Translation**: Implementation of `calib_app.m` logic in Kotlin.
- **Processing Pipeline**:
    1. **Dominant Modes**: FFT-based spatial filtering.
    2. **Normalization**: Precise $Response = 100 \times (I_0 - I) / I_0$ formula.
    3. **Regression**: Linear fit for Calibration (RI) and Detection (Concentration) modes.
    4. **LOD Calculation**: Limit of Detection based on $3 \times \sigma$ of the baseline signal.
- **Visualization**: Interactive graphs using MPAndroidChart.

## Project layout

```
POFSensorApp/
├── app/
│   └── src/main/java/com/pofsensor/app/
│       ├── analysis/       # Scientific engine, ViewModels, and Data Models
│       ├── camera/         # Camera2 implementation & scientific defaults
│       ├── capture/        # Burst capture service & logic
│       ├── data/           # Shared POF data structures (RoiRect, ColorChannel)
│       ├── storage/        # File I/O and DataStore repositories
│       ├── ui/
│       │   ├── screens/    # Calibration/Detection Flows, ROI Setup, Graphs
│       │   ├── components/ # ROI Overlays, Camera Previews, Charts
│       │   └── theme/      # Lab-specific M3 styling
│       └── util/           # Permissions, Logging, and Math helpers
```

## Build & Run

1. **Requirements**: Android Studio Koala (2024.1.2)+, AGP 8.5, Kotlin 2.0.
2. **Device**: Samsung A16 (Target API 34).
3. **Setup**:
    - Grant **Camera** and **All Files Access** permissions.
    - Perform **ROI Setup** once per physical fiber alignment.
    - Use **Capture** to acquire data.
    - Use **Analysis** (Calibration or Detection) to process sessions.

## Scientific Processing Details

- **Channel Selection**: Ability to switch between R, G, and B channels post-capture.
- **Smoothing**: Moving average filter applied to raw intensity arrays.
- **Regression**: Automatic slope and $R^2$ calculation.
- **LOD**: Computed using the standard deviation of the normalized baseline fluctuations.
