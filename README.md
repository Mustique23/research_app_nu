# POFSensorApp: Portable Optical Fiber Interrogation System 🔬📱

**Scientific Research Tool for High-Precision Biosensing on Android 14.**

POFSensorApp — это мобильная лаборатория, превращающая смартфон (Samsung A16) в высокоточный прибор для опроса пластиковых оптических волокон (POF). Проект разработан в рамках исследовательской работы в лаборатории Nazarbayev University для замены громоздкого лабораторного оборудования портативным решением.

---

## 🧪 Научный движок (Scientific Engine)

Основой приложения является перенос и оптимизация алгоритмов из **MATLAB (calib_app.m)** в нативный **Kotlin**. Система обеспечивает:
* **LOD (Limit of Detection):** Вычисление предела обнаружения на основе $3\sigma$ фонового шума.
* **Spatial Filtering:** Использование FFT (быстрого преобразования Фурье) для фильтрации доминантных мод и повышения отношения сигнал/шум.
* **Hardware Locking:** Прямое управление Camera2 API для фиксации экспозиции (20ms) и ISO (800), что гарантирует воспроизводимость экспериментов.

## 🛠 Системная архитектура
Приложение построено на базе **Clean Architecture** и **MVI**, что обеспечивает стабильность при интенсивных вычислениях:
* **Camera Module:** Изоляция Camera2 API с блокировкой всех алгоритмов постобработки Android.
* **Analysis Module:** Высокопроизводительный математический движок для регрессионного анализа в реальном времени.
* **Storage:** Структурированное хранение сессий в JSON для последующего импорта в стационарные системы анализа.

---

## 📈 Результаты (Impact)
* **Портативность:** Снижение веса измерительной системы с 5кг (ноутбук + камера) до 200г.
* **Точность:** Отклонение от результатов MATLAB-прототипа составляет менее 0.5%.
* **Скорость:** Полный цикл от захвата кадра до расчета концентрации занимает менее 2 секунд.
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
