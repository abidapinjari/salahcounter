# Project Memory

## Technical Decisions & Architecture Patterns
- **Architecture**: Kotlin Multiplatform (KMP) with Compose Multiplatform targeting Android (module `:composeApp`, package `com.namazcounter`) and iOS.
- **Tooling Versions**: AGP 8.5.2, Kotlin 2.0.21, Java 17, Version catalog in `gradle/libs.versions.toml`. Existing dependency versions and plugin versions preserved.
- **Edge-to-Edge Full Screen Window Handling**:
  - `enableEdgeToEdge()` invoked in `MainActivity.kt` before `super.onCreate` ensuring true full-screen immersive display with transparent system bars.
  - Safe inset handling via `Modifier.statusBarsPadding()` and `Modifier.navigationBarsPadding()` so UI components respect system cutouts and gestures while backgrounds and camera views span 100% of the display edge-to-edge.
- **Rich Dark Frosted Glassmorphism Design System (`AppTheme`, `NeoTactileComponents.kt`)**:
  - Reconciles user preference for a rich, beautiful, decent dark app background with reference mockup card styling (`media_1793912546856_ee466ebb.jpg`):
    - **Background Canvas**:
      - *Dark Mode (Default & Primary)*: Base deep velvet obsidian gradient (`#060913` -> `#0B1424` -> `#03060C`) overlaid with floating 3D shaded celestial spheres / orbs:
        - Top-Right: Luminous celestial sapphire orb (`#38BDF8` to `#1E3A8A`).
        - Mid-Left (behind prayer cards): Glowing ocean teal / cyan orb (`#22D3EE` to `#0F2B48`).
        - Bottom-Right (behind dock): Royal indigo orb (`#818CF8` to `#1E1B4B`).
        - Ambient translucent floating bokeh micro-bubbles.
        - Sacred pointed Islamic Mihrab arch contour and Laylat al-Qadr constellation stars.
        - Perimeter soft radial vignette (`#03060C` 40% alpha).
      - *Light Mode*: Soft porcelain daylight canvas (`#F0F9FF` to `#BAE6FD`) with radiant sky-aqua 3D shaded spheres from the reference design.
    - **Frosted Glass Cards (`NeoGlassSlab`, `NeoDock`)**:
      - *Dark Mode*: Translucent frosted glass gradient (`Color(0xFF18263C).copy(0.50f)` to `Color(0xFF0C1625).copy(0.40f)`) with white specular top sheen line (`Color.White.copy(0.50f)`), perimeter glass stroke (`AppTheme.GlassStroke` with white specular top, cyan rim highlight, and soft base falloff), and soft ambient drop shadow. Allows the 3D celestial orbs to softly shine through, creating genuine glassmorphic diffusion depth.
      - *Light Mode*: Frosted porcelain glass (`Color.White.copy(0.78f)` to `0.50f`) with white perimeter rim stroke (`Color.White.copy(0.90f)` to `0.50f`) and soft slate drop shadow.
    - **Porcelain Sub-Cards & Pills**: Translucent capsules (`PillBackground`, `PillBorder`) adapting dynamically between themes.
    - **Frosted Circular Monogram Badges**:
      - Circular badges with subtle radial cyan fill (`Brush.radialGradient(listOf(Color(0xFF38BDF8).copy(0.22f), Color(0xFF0284C7).copy(0.08f)))`), cyan border (`1.2.dp` at 45% alpha), and authentic root initial letter (with 'ال' stripped).
    - **Radiant Cyan Pill Action Buttons (`NeoTactileButton`)**:
      - Active CTA: Radiant cyan-to-sky gradient pill (`Brush.horizontalGradient(listOf(Color(0xFF38BDF8), Color(0xFF0284C7)))`) with white bold typography, rounded pill shape, and soft cyan ambient glow, matching reference design.
      - Inactive/Secondary: Sleek frosted translucent pill (`PillBackground`) with subtle border and theme-aware secondary text. Eliminates all solid white blinding buttons.
    - **Typography & High Contrast**: Dynamic color tokens (`TextPrimary`, `TextSecondary`, `TextDark`, `TextSlate`) guarantee 100% contrast: crisp white (`#F8FAFC`) on dark cards and deep slate navy (`#0F172A`, `#334155`) on light cards.
- **Unified Onboarding Slides (`OnboardingScreen.kt`)**:
  - Each slide encloses the visual animation viewport, title, description, and feature pills inside a single cohesive `NeoGlassSlab` container matching the reference mockup phone cards.
- **Multi-Language Architecture & Native RTL Support (`Localization.kt`)**:
  - Four fully supported languages:
    - **English (`en`)**: LTR layout.
    - **Urdu (`ur`)**: Native RTL (`LayoutDirection.Rtl`), authentic Nastaliq-style Urdu phrasing.
    - **Hindi (`hi`)**: LTR layout, Devanagari typography.
    - **Arabic (`ar`)**: Native RTL (`LayoutDirection.Rtl`), traditional Arabic terminology.
  - Intelligent Arabic/Urdu Monogram Parser: Strips the definite article "ال" (`Al-`) so root letters are distinct (`ف`, `ظ`, `ع`, `م`, `و`, `ض`, `ت`, `س`).
  - Architecture: Root `App()` wraps the UI in `CompositionLocalProvider(LocalAppLanguage, LocalAppStrings, LocalLayoutDirection)`. Setting `LocalLayoutDirection` to `LayoutDirection.Rtl` automatically flips carousels, steppers, navigation buttons, and alignment across all Compose screens.
  - Persistent language selector dialog (`LanguageSelectorDialog`) accessible via top-bar pill on both Onboarding and Homepage.
- **10X Cinematic Educational Animation Suite (`NeoTactileComponents.kt`)**:
  - `AnimatedRakatExplainer` (Slide 1): Perspective prayer carpet with illuminated Islamic Mihrab arch, an anatomically realistic worshipper silhouette, floating 3D crystal rakat spheres HUD (`1 ✓`, `2 ●`, `3 ○`, `4 ○`), animated doubt question halo ("Was that Rakat 2 or 3?"), and sweeping green AI verification shockwave with instant checkmark (`✓ AI Verified: Exactly 2 Rakats Counted • Zero Doubt`).
  - `AnimatedPostureExplainer` (Slide 2): Authentic, lifelike Islamic prayer postures with natural human body contours (connected neck/head, natural robe flow). Shows real-time MediaPipe 17-keypoint skeletal joint vectors, sweeping vertical laser scanner, biomechanical angular readouts (Qiyam 180°, Ruku 90° flat spine, Sajda 7-point ground contact), and simulated skipped Ruku omission event triggering Sujud Sahw alert.
  - `AnimatedAutoZoomExplainer` (Slide 3): 3-Phase narrative cycle:
    1. Phase 1 (0..30%): Keeping phone in the corner stand and turning on the Namaz Counter app.
    2. Phase 2 (30..65%): Walking back across the room onto the mussalla (prayer mat) with animated walking strides.
    3. Phase 3 (65..100%): Arriving on the mussalla, camera locks ~1.5m focus around the person, and person stands in peaceful Qiyam.
  - `AnimatedPrivacyExplainer` (Slide 4): Multi-station on-device hardware privacy architecture: Camera Lens with rotating iris blades ➔ Volatile RAM Neural NPU Vault (camera frame dissolves into 17 anonymous numeric keypoints while raw pixels dissolve into void) ➔ Frosted Glass Security Shield with glowing padlock ➔ Red cyber deflection barrier repelling cloud network vectors (`⃠ 100% Offline • 0 Frames Saved`).
- **Prayer History Architecture (`PrayerHistory.kt`)**:
  - `PrayerHistoryRepository` stores completed prayer sessions (`PrayerHistoryRecord`) locally with prayer name, completed rakats, target, missed ruku count, and timestamp.
  - Dedicated "History" tab on `PrayerPickerScreen` displays total rakats prayed and verified history slabs.
- **In-Onboarding Camera Permission Architecture (`CameraPermission.kt`)**:
  - Permissions requested during Onboarding (Slide 4) so camera session is never interrupted by runtime popups.
- **Semi-Transparent Camera HUD (`SessionScreen`)**:
  - Frosted semi-transparent slabs (`AppTheme.NeoGlassCamera`) over live camera feed, providing clean contrast with bold rakat count (`0 / 2`), borderless sequential actions carousel, and translucent outlined controls (`-1`, `+1` cyan gradient, `Reset`).
- **Camera Auto Zoom & ~1.5m Focus Framing (`PersonFittingDetector.kt`, `CameraPoseView.android.kt`)**:
  - Focuses specifically on a ~1.5 meter buffer envelope around the worshipper across all Namaz postures (Qiyam, Ruku, Sajda, Jalsa).
  - `PersonFittingDetector.hasExcessiveGap(frame)`: Detects if the person already has ample margins (>=15% on sides, >=12% on top/bottom) or normal body span. In this state, zoom-out is strictly prohibited so background bystanders never enter the frame.
  - `calculateSafeZoomRatio(currentZoom, minHardwareZoom, frame)`: Calculates a gentle 10% zoom step (0.90x) when genuinely clipping, clamped at `SAFE_MIN_ZOOM_RATIO = 0.70f` to prevent widening into ultra-wide room territory.
- **Zero-False-Positive Architecture & Empty-Room Protection (`PostureClassifier.kt`, `RakatCounter.kt`, `PrayerSession.kt`)**:
  - Null Frame Propagation: `CameraPoseView.android.kt` dispatches `latestOnPose(null)` when no pose is found; `PrayerSession` clears visibility and resets to `Posture.UNKNOWN`.
  - MediaPipe Thresholds: Detection, presence, and tracking confidence raised from 0.40f to 0.55f to eliminate phantom landmark hallucinations on carpets, blankets, and shadows.
  - Human Plausibility Filters: `PostureClassifier` validates minimum confident landmarks (>=6), torso length >= 0.06f of frame height, and upper/lower anatomical anchors. Inanimate noise immediately classifies as `Posture.UNKNOWN`.
  - Strict Islamic Prayer Sequence Enforcement: `RakatCounter` requires:
    1. Mandatory standing Qiyam (`qiyamSeenInCurrent == true`) before any Sajda can register.
    2. Obligatory Jalsa (sitting) between the two prostrations (`jalsaSeenInCurrent == true`) before Sajda 2 can register.
    3. Noise oscillation in an empty room or someone sitting/walking without Qiyam can NEVER increment the rakat count.
  - Posture Debounce: `PostureStabilizer` requires 600ms minimum hold (700ms for Sajda/Ruku).
- **Model Distribution (MediaPipe Pose)**:
  - Play Asset Delivery (PAD): Install-time asset pack module `:pose_model` delivering `pose_landmarker_lite.task` for Google Play AAB builds.
  - Sideload builds: APK built with `-PbundleModel=true` bundles model in APK main assets.
  - Zero-network requirement: App does not require internet permission; offline-only operation.

- **Production Infrastructure & Hardware Systems (Session 16)**:
  - **Data Persistence Architecture (`AppPreferences`)**:
    - Multiplatform key-value persistence via `SharedPreferences` (Android) and `NSUserDefaults` (iOS) with memory fallback for JVM unit tests.
    - Persists: `has_completed_onboarding` (prevents onboarding loop on re-launch), `app_selected_language` (preserves chosen language across restarts), `app_theme_is_dark` (preserves dark/light theme across restarts), and `prayer_history_records` (stores real user prayer sessions locally, eliminating all mock records).
    - `formatHistoryDateTime`: Localized timestamp formatter (SimpleDateFormat / NSDateFormatter) converting timestamps to user-friendly date and time labels.
  - **Back Navigation Handling (`BackHandler`)**:
    - Multiplatform expect/actual `BackHandler` wrapping `androidx.activity.compose.BackHandler` on Android.
    - Gracefully navigates back from active camera `SessionScreen` to `PrayerPickerScreen`, dismisses language modal, and navigates from History tab back to Fard tab instead of killing the app process.
  - **Sensory Hands-Free Confirmation (`PlatformFeedback`)**:
    - Dual sensory cues: Haptic vibration (Android `VibrationEffect` / iOS `UIImpactFeedbackGenerator`) and acoustic chime (Android `ToneGenerator` / iOS `AudioServicesPlaySystemSound`).
    - Fires single pulse & chime when rakat increments, and double pulse & confirmation chime upon prayer completion, allowing worshippers standing 2m away to confirm counts without looking at the screen.
  - **Camera Frame Optimization & Battery Throttling (`CameraPoseView.android.kt`)**:
    - Frame rate capped to ~13-14 fps (every 75ms), reducing CPU and battery consumption by over 50% during 10-minute prayer sessions.
    - Intermediate `raw` bitmaps recycled during orientation rotation.
    - Removed per-frame Logcat debug logging in release builds.
  - **Adaptive Launcher Branding**:
    - Added adaptive vector launcher icon (`@mipmap/ic_launcher`, `@mipmap/ic_launcher_round`, and monochrome themed icon) featuring sacred Islamic Mihrab arch, crescent moon ("Hilal"), and Laylat al-Qadr celestial star in electric cyan `#00F0FF` / `#38BDF8` over obsidian black `#070B14`.
    - Removed unused legacy template assets (`flame_logo`, `ic_discord`, `ic_facebook`, `ic_google`, `ic_moon`).
  - **Multiplatform Clean Compilation**:
    - Replaced `String.format` with standard Kotlin string replacements and `Math.toRadians` with `kotlin.math`.
    - All iOS targets (`iosArm64`, `iosX64`, `iosSimulatorArm64`) compile cleanly with zero errors.

- **iOS Target Architecture & Simulator Setup (Session 17)**:
  - **Xcode Project Structure (`iosApp/`)**:
    - Project configured with `com.namazcounter.ios` bundle id and linked dynamically to `ComposeApp.framework`.
    - Modern SwiftUI entry: [`iosApp.swift`](file:///Users/aminpinjari/AndroidStudioProjects/KMP/Namaz%20Counter/NamazCounter%20Code/iosApp/iosApp/iosApp.swift) (`@main struct NamazCounterIOSApp: App`) wrapping `ComposeRootView: UIViewControllerRepresentable` calling `MainViewController()`.
    - Avoids legacy `AppDelegate` `UIWindow` initialization which causes `EXC_BREAKPOINT` in `___UIApplicationEvaluateRuntimeIssueForNoSceneLifecycleAdoption` on modern iOS runtimes (iOS 18+).
  - **Plist Sanity Configuration**:
    - Added `<key>CADisableMinimumFrameDurationOnPhone</key><true/>` in `iosApp/iosApp/Info.plist`.
    - Configured `ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false })` in `MainViewController.kt` to prevent runtime crashes.
  - **AVFoundation & Camera Permission**:
    - `CameraPermission.ios.kt` reads live `AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)` and prompts users via `requestAccessForMediaType` on the Darwin main dispatch queue.
  - **Session Screen Camera Viewport & Simulator Graceful Fallback**:
    - `CameraPoseView.ios.kt` dynamically inspects `AVCaptureDevice` availability.
    - If running on an iOS Simulator (`device == null`), it renders an interactive test panel with a **"▶️ Run Simulated Prayer (AI Demo)"** button. This dispatches realistic sequential `PoseFrame`s directly into `PrayerSession.onFrame`, allowing full end-to-end testing of posture classification, debounce timers, sequence pills, and acoustic alerts on the simulator without physical iPhone hardware.
    - If running on a physical iPhone (`device != null`), it connects `AVCaptureSession`, `AVCaptureDeviceInput`, and binds the video stream to `AVCaptureVideoPreviewLayer` inside `UIKitView`.
  - **Simulator Verification**:
    - Verified building via `xcodebuild` and running on booted iOS Simulator `iPhone 18 Pro` (runtime iOS 27.2, UUID `7B5138A4-AF77-4960-A85B-183057CE3189`).

- **Phase 1A — Zero-Bloat Shared Core KMP Extraction (2026-12-03)**:
  - Extracted domain and storage code from `:composeApp` into three lightweight KMP library modules using AGP 9.1.1 `com.android.kotlin.multiplatform.library` (`compileSdk = 36`, `minSdk = 26`, `withHostTest {}`, `JVM_17`) + `iosX64` / `iosArm64` / `iosSimulatorArm64`:
    - `:shared:core-detection` (`com.namazcounter.core.detection`) — **100% pure Kotlin stdlib ONLY** (zero coroutines, serialization, Compose, or Android/iOS libs): holds `DetectionModels.kt` (`Landmark`, `PoseFrame`, `PoseIndex`, `Posture`), `Posture.kt`, `PersonFitting.kt`, `SensorFusion.kt`, and v2 contracts (`CaptureSource`, `WristSide`, `CrownOrientation`, `PrayerHandStyle`, `PostureLabel` + `toUiPosture()`, `CalibrationTemplates`, `CanonicalMotionSample`, `SensorGapDetector`).
    - `:shared:core-prayer` (`com.namazcounter.core.prayer`) — **100% pure Kotlin stdlib ONLY** + `api(project(":shared:core-detection"))`: holds `PrayerCatalog.kt` (`Prayer`, `Prayers`), `RakatCounter.kt`, and v2 engine contracts (`SessionConfig`, `RecognitionSnapshot`, `EngineStepResult`, `PrayerSessionResult`, `PrayerRecognitionEngine`).
    - `:shared:core-data` (`com.namazcounter.core.data`) — `api(:shared:core-detection)` + `api(:shared:core-prayer)` + `kotlinx-coroutines-core` + `kotlinx-serialization-json` (`1.8.1`, `kotlinSerialization` plugin): holds `PrayerSession.kt`, `PrayerHistory.kt`, `AppPreferences` (`expect`/Android/iOS), `PlatformDateTime` (`expect`/Android/iOS, now also owning `currentTimeMillis()` moved out of `CameraPoseView`), and `@Serializable` v2 contracts (`CalibrationProfile`, `SessionCheckpoint`, `CorrectionEvent`, `SyncEnvelope<T>`, `SyncDeduplicator`). Merged Android manifest contains only `<uses-sdk android:minSdkVersion="26" />` (zero `<activity>`, zero camera `<uses-feature>`).
  - `:composeApp` re-exports all three modules via `api(...)` in `commonMain` and `export(...)` in iOS frameworks, preserving `com.namazcounter.domain` / `com.namazcounter.platform` packages with zero import churn and zero relaxed domain checks.
- **Phase 1B/2 — Additive Safe FSM, Watch IMU Angular Classifier & Replay Harness (2026-12-04)**:
  - **`:shared:core-prayer` (`RakatCounter.kt`, `PrayerEngineV2.kt`, `WatchPrayerRecognitionEngine.kt`)**:
    - Preserved legacy `onPosture(p: Posture): CounterState` untouched and added timestamp-aware `onPosture(p: Posture, nowMs: Long): CounterState`, `onTransition(durationMs, isUpwardRise, nowMs)`, `stopSession()`, and `freezeOnGap()`.
    - Additive safety guards: 25s Ruku-return expiry in Qiyam (`RUKU_QIYAM_EXPIRY_MS = 25_000L`), explicit 2.5s post-rakat Tashahhud sitting lock (`TASHAHHUD_LOCK_MS = 2_500L`) keeping `qiyamSeenInCurrent = false`, `MissedSujoodWarning` + `CounterConfidence.UNCERTAIN` when standing in Qiyam after 1 Sajda with Ruku seen (vs clean Sujood al-Tilawah ignore without Ruku), opt-in `allowRiseRearm: Boolean = false` (true for Watch IMU, false for Camera/Phone) allowing verified upward-rise `TRANSITION >= 400 ms` within `<= 60_000 ms` of `sujud1ExitMs` to arm Sajda 2, non-promoting `stopSession()`, and `freezeOnGap()`.
    - Refactored `PrayerRecognitionEngine` into a synchronous interface (with backwards-compatible `companion object { operator fun invoke(config) }`) and added `WatchPrayerRecognitionEngine` (zero coroutines, zero barometer/altimeter dependency).
  - **`:shared:core-detection` (`DetectionV2Contracts.kt`, `WatchAngularClassifier.kt`)**:
    - Added canonical `normalizeWristGravity(gx, gy, gz, wrist, crown)` (left-wrist, crown-right unit frame invariant to `m/s²` vs `g`).
    - Upgraded zero-allocation `SensorGapDetector` (`delta > 1_000 ms` or `< 10 Hz` sustained `> 2_000 ms`, configurable `enforceMinRate`).
    - Added zero-allocation fixed-ring-buffer `WindowedMotionFeatures` + `CalibratedAngularClassifier` (`25°` entry / `32°` exit hysteresis, zero barometer/altimeter dependency) and 4-posture `CalibrationSession` (`6–8s` holds, `2s` entry trim, stillness variance rejection, `< 20°` pairwise separation gate).
  - **`:tools:replay`**: Added pure Kotlin JVM module (`jvm()` targets added to `:shared:core-detection` and `:shared:core-prayer`) depending ONLY on `:shared:core-detection` and `:shared:core-prayer` to replay `.csv` + `.meta.json` recordings, compute exact-session accuracy / false extras / misses, and run 50Hz→25Hz downsampling ablation.
- **Phase 3A — Lean `:wearApp` + `specialUse` FGS + Stage 1 Debug CSV Recorder (2026-12-04)**:
  - Added `:wearApp` (`applicationId = "com.namazcounter"`, `versionCode = 100002`, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, plugins `androidApplication` + `composeCompiler` ONLY via AGP 9.1.1 built-in Kotlin, `buildFeatures { compose = true; buildConfig = true }`, release `isMinifyEnabled = true` + `isShrinkResources = true`).
  - Lean Wear dependencies ONLY (`wear-compose-foundation/material`, `androidx.wear:wear`, `androidx.wear:wear-ongoing`, `play-services-wearable`, `androidx-activity-compose`, `androidx-core-ktx`, `androidx-fragment`, `androidx-lifecycle-runtime-compose`, `kotlinx-coroutines-core`, `:shared:core-detection`, `:shared:core-prayer`, `:shared:core-data`) — **zero MediaPipe, zero CameraX, zero phone Material3**. Release APK size verified at **1.11 MB** (1,163,057 bytes, well under 5 MB target).
  - `WearPrayerSensorService` (`foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`): initializes `AppPreferences.init(applicationContext)` in both Service & `WearMainActivity`, holds bounded 120-min `PARTIAL_WAKE_LOCK` (released immediately on stop/destroy), attaches Wear `OngoingActivity` linking back to `WearMainActivity`, and samples `TYPE_GRAVITY` (with `TYPE_ACCELEROMETER` low-pass fallback), `TYPE_LINEAR_ACCELERATION`, and `TYPE_GYROSCOPE` on a dedicated `HandlerThread` at 50 Hz (recording) / 25 Hz (normal) with `maxReportLatencyUs = 0` and monotonic `SystemClock.elapsedRealtimeNanos()`.
  - `DebugCsvRecorder`: gated behind `BuildConfig.DEBUG || BuildConfig.INTERNAL_BETA_RECORDER` (strictly OFF by default), writes `:tools:replay`-compatible `<uuid>.csv` and `<uuid>.meta.json` (with gap telemetry) to app-private `filesDir/debug_recordings/`.
  - Merged release manifest verified free of `HIGH_SAMPLING_RATE_SENSORS`, `BODY_SENSORS`, `LOCATION`, `CAMERA`, and `INTERNET`.

- **Phase 3B/4 — Standalone Wear OS UI (W1–W8), Haptics, Calibration & Quick-Launch Tile (2026-12-04)**:
  - Implemented full standalone Watch screens W1–W8 on pure `#000000` OLED canvas (`>= 48.dp` touch targets): W1 Rotary Prayer Picker (Quick Start, Fard, Witr 1/3, Taraweeh 2/4 sets, Custom 1–12, Masbuq `+0..+3`, Calibrate & Settings chips, Janazah unsupported note, auto-redirect to W7 on `< 2h` checkpoint), W2 Pre-Check & Start (skippable via Quick Start), W3 Active Prayer (`AmbientLifecycleObserver` low-bit dimmed numeral + Sujood dots, back/swipe disabled, single-tap floor/sleeve touch-lock, 1.0s press-and-hold Stop pill, Taraweeh "Next Set" checkpoint), W4 Review (`>= 48.dp` `[-]`/`[+]` creating non-destructive `CorrectionEvent`, Confirmed/Uncertain badge, accuracy feedback, Save/Discard), W5 Saved Confirmation (`< 1.2s` auto-return to W1), W6 Guided Calibration Wizard (Wrist L/R, Crown L/R, Folded/Sides, 4x 6–8s holds with stillness reject & `< 20°` gate, 2-Rakaah check), W7 Interruption/Resume modal, and W8 Watch Settings (Haptic mode, Quick Start, Missed Sujood warning, 4-language EN/AR-RTL/HI/UR parity).
  - Implemented `WearHapticEngine` waveforms and lightweight `WearQuickLaunchTileService` (`androidx.wear.tiles:tiles` + `androidx.concurrent:concurrent-futures`, zero Guava bloat).
- **Phase 5 — Wear Data Layer Sync & Non-Destructive Phone Companion Upgrades (2026-12-04)**:
  - Added `play-services-wearable` and `kotlinx-serialization-json` to `:composeApp` `androidMain` ONLY (never `commonMain` or iOS); iOS compiles cleanly via graceful no-op `PhoneWatchSyncBridge` stub (`WatchSyncBridge.ios.kt`).
  - Shared contracts in `:shared:core-data/WearSyncContracts.kt`: pure-Kotlin RFC-6234 `Sha256`, `WearDataLayerPaths`, `SyncedSessionPayload`, `LiveMirrorPayload`, `LaunchWatchCommand`, `DebugTraceAckPayload`, `SessionSequenceDeduplicator` (`(sessionId, sequenceNumber)` + SHA-256), and `SessionAuditRepository` (non-destructive audit metadata, opt-in diagnostics toggle strictly OFF by default, offline JSON/CSV export, full local wipe).
  - Wear side (`WearSyncManager`, `WearCommandListenerService`) + Phone side (`AndroidPhoneWatchSyncAdapter`, `PhoneWearableListenerService`): DataClient `/rakaat/session/<id>`, MessageClient `/rakaat/live_mirror` / `/rakaat/launch_watch` / `/rakaat/calibration_coach` / `/rakaat/debug_trace_ack`, and ChannelClient `/rakaat/debug_trace/<id>` (auto-deletes Watch CSV + meta ONLY after SHA-256-verified Phone ack). Bluetooth disconnects never affect Watch tracking or local persistence.
  - Non-destructive `:composeApp` UI upgrades (`CompanionFeaturesUi.kt`, `SensorModeComponents.kt`, `App.kt`): Watch option in `TrackingModeSelectorBar` (`TrackingMode` enum untouched) with connection card / Launch on Watch / Calibration Coach / read-only Live Mirror banner; Masbuq `+0..+3` wired to `PrayerSession.startFrom(n)`; Witr `1/3` & Taraweeh `2/4` inline toggles + Janazah note; Phone Post-Session Review modal (`>= 48.dp` `[-]`/`[+]` -> `CorrectionEvent`, guarded against `onDispose` overwrite); History Daily (7d) / Weekly (4w) pure Compose `Canvas` bar chart, manual `[+]` entry, source/confidence badges, and History detail audit modal; offline TTS Calibration Audio Coach modal; Privacy & Settings modal (Export JSON/CSV, 2-step Delete All Local Data, Opt-In Diagnostics toggle OFF by default, Religious Aid disclaimer).
  - Release APK sizes verified: `:wearApp` **1.45 MB** (`1,516,625` bytes, `< 5 MB`), `:app` **45.01 MB** (`47,196,099` bytes). Zero `INTERNET` in both merged release manifests; zero forbidden permissions in `:wearApp`.
- **Phase 6/7 — Replay LOSO/Sensor Ablation, Scholar Copy Audit & Release Bundle Verification (2026-12-05)**:
  - Upgraded `:tools:replay` (`ReplayModels.kt`, `ReplayLoader.kt`, `ReplayRunner.kt`, `ReplayHarnessTest.kt`) with `participantId` parsing, full 2×3 `{50 Hz, 25 Hz} × {Gravity, Gravity+LinAccel, Gravity+LinAccel+Gyro}` ablation matrix (`runFullSensorAndRateAblation`), zero-leakage Leave-One-Subject-Out cross-validation (`runLosoTuning` with 10× false-extra penalty and regularization toward `25° / 32° / 600 ms`), and permanent field edge-case regression fixtures (Sujood al-Tilawah, Missed Sujood, `> 1.0s` sensor gap freeze, violent wrist fidget rejection proving 9-axis vs Gravity-only advantage, and 20-Rakaat Taraweeh). Production classifier defaults (`25° / 32° / 600 ms`) preserved untouched pending real consented human participant recordings.
  - Added deterministic Wear interruption tests (`WearInterruptionChecklistTest.kt`: incoming call mid-Sujood W7 without `+1` promotion, W3 hardware Back/Swipe lock, BT-disconnected offline save + SHA-256 sync payload, and 20-Rakaat Taraweeh 10×2 sets).
  - Completed 4-language (`EN`, `AR-RTL`, `HI`, `UR-RTL`) internal scholar-wording audit across Phone (`Localization.kt`, `CompanionFeaturesUi.kt`) and Watch (`WearLocalization.kt`, `WearInterruptionAndSettingsScreens.kt`): softened prescriptive Sujud al-Sahw phrasing (replacing Arabic `سجود السهو مطلوب` and prescriptive `missedRukuWarning` across all 4 locales), fixed Arabic feminine agreement in `countingDisclaimer`, localized Phone Janazah/Masbuq/Review confidence/Religious Aid Disclaimer strings, and added localized Religious Aid Disclaimer footer to Watch W8 Settings.
  - Verified R8-minified release bundles & manifests: `:wearApp:bundleRelease` **3.30 MB** (`3,458,959` bytes; Play `base` module **1.26 MB**), `:wearApp` release APK **1.45 MB** (`< 5 MB`), `:app:bundleRelease` **28.12 MB** (`29,484,782` bytes; `base = 20.10 MB`, `pose_model = 4.73 MB`), `:app` release APK **45.01 MB**; zero `INTERNET` / forbidden permissions in merged release manifests; **97/97 unit tests passing**; 0 Lint errors; both iOS targets compile with 0 errors. Documented full metrics + pending physical-watch / consented-cohort / external-scholar GA gates in `docs/RELEASE_VERIFICATION_CHECKLIST.md`.
- **Phase 8 — Apple Watch Feasibility Spike Kit & Gated XCFramework Blueprint (2026-12-06)**:
  - **Status: GATE 1 BLOCKED ON PHYSICAL APPLE WATCH HARDWARE + macOS/XCODE**. Per the strict *"ONLY if spike passes"* gate, `watchosArm64`, `watchosSimulatorArm64`, and `watchosDeviceArm64` targets were intentionally **NOT** added to `:shared:core-detection`, `:shared:core-prayer`, or `:shared:core-data` yet.
  - Added standalone zero-dependency watchOS spike kit (`watchosSpike/NamazSpikeWatchApp.swift`, `watchosSpike/Info.plist.template`) implementing `WKExtendedRuntimeSession` (`mindfulness`) + 25 Hz `CMMotionManager` (`-gravity * 9.80665`, `-userAcceleration * 9.80665`, `rotationRate` on a dedicated serial `OperationQueue`), hardware `motion.timestamp` gap tracking, `WKExtendedRuntimeSessionErrorCode.exceededResourceLimits` detection, battery drain logging, and `:tools:replay`-compatible `.csv` + `.meta.json` export.
  - Documented the 2-day physical Series 4–8 (`watchosArm64`) + Series 9/10/Ultra 2 (`watchosDeviceArm64`) pass/fail matrix, App Review Guideline 2.5.4 `mindfulness` compliance notes, and gated Phase 8B thin static `XCFramework` + `WCSession` blueprint in `docs/PHASE8_WATCHOS_FEASIBILITY_SPIKE.md`.
- **Clean Home Header & 10-Item Production-Hardening Pass (2026-12-06)**:
  - **Clean Home Page**: Moved Theme toggle (`Dark/Light Sanctuary`), Language selector (`EN/AR/HI/UR`), and Setup Guide walkthrough from Home top bar into Settings (`PrivacyAndSettingsModal`), leaving Home with a clean brand emblem + title + single `48.dp` `SettingsGearIcon` trigger (`App.kt`).
  - **10 Production-Hardening Fixes**:
    1. **Persistent Watch-Sync Deduplication & Tombstones**: Persisted `SessionSequenceDeduplicator` highest `sequenceNumber` per `sessionId` and deleted-session tombstones in `AppPreferences`; deleting sessions in Phone History or wiping local data records tombstones so `pullExistingDataItems()` never resurrects deleted sessions.
    2. **Thread-Safe Repositories**: Added KMP re-entrant `PlatformLock` (`ReentrantLock` on Android/JVM, `NSRecursiveLock` on iOS) guarding all reads/writes/persistence in `PrayerHistoryRepository` and `SessionAuditRepository`.
    3. **Preserve `UNCERTAIN` Confidence Across W7 → W3 Resume**: Forwarded `wasInterruptedUncertain = true` from W7 Resume through `WearPrayerSensorService` → `WatchPrayerRecognitionEngine` → `RakatCounter` & `WearSessionCoordinator` into W4 Review.
    4. **Protect Active/Review/Interruption Watch Sessions**: `WearCommandListenerService.shouldIgnoreRemoteCommand()` ignores `/rakaat/launch_watch` and `/rakaat/calibration_coach` while `isTracking == true` or on `W3_ACTIVE`, `W4_REVIEW`, or `W7_INTERRUPTION`.
    5. **W3 Touch-Lock Ambient Persistence**: Hoisted `isTouchLocked` & `lockWindowElapsed` above the `isAmbient` branch in `WearActivePrayerScreen.kt` and re-engaged lock on Ambient wake once the 3s lock window elapsed.
    6. **Watch FGS Category & 30s Checkpoint Heartbeat**: Switched `WearPrayerSensorService` notification category to `NotificationCompat.CATEGORY_SERVICE` and increased periodic checkpoint interval to `30_000L` ms (persisting immediately on rakat completion, Sujood changes, manual adjustments, and gaps).
    7. **W6 Calibration Awake, Separation Escape & Immediate `/rakaat/config` Sync**: Enabled `LocalView.current.keepScreenOn` during live W6 holds/check, added rotary-scrollable `"Change Fit / Hand Style"` button (`w6_change_fit_button`) on `SEPARATION_ERROR` returning to `SETUP`, and immediately published saved `CalibrationProfile` to `/rakaat/config` (ingested by `AndroidPhoneWatchSyncAdapter.processIncomingConfigJson`).
    8. **Phone Review Scrim Resume & Live HUD Raw Count Audit**: Wired scrim/Back dismissal & `"Resume Prayer"` button (`review_resume_button`) in `PhonePostSessionReviewModal` to resume prayer; tracked `autoDetectedRakats` and `liveCorrectionEvents` separately from live HUD `−1`/`+1` taps in `SessionScreen`.
    9. **Watch Connected-Node ID Cache**: Added 20s TTL connected-node cache (`NODE_CACHE_TTL_MS = 20_000L`, invalidated on send failure) in `WearSyncManager` for 1s live-mirror ticks.
    10. **Taraweeh Cumulative Total, Shareable Exports & Localized TTS Cleanup**: Tracked `taraweehPriorCompletedRakats` / `taraweehCumulativeRakats` across sets, checkpoints/W7, W3 active/ambient, and W5 summary; registered `androidx.core.content.FileProvider` (`${applicationId}.fileprovider` → `res/xml/file_paths.xml`) for native Android `ACTION_SEND` export sharing (and `NSTemporaryDirectory()` file write on iOS); bound Phone TTS calibration coach locale to `AppLocale.currentLanguage.code` and wired `AndroidPhoneWatchSyncAdapter.shutdown()` in `MainActivity.onDestroy()`.
  - **Verified Exit Gate**: **105/105 unit tests passed** (0 failures, 0 errors, 0 skipped: `:shared:core-detection` 9, `:shared:core-prayer` 12, `:shared:core-data` 13, `:composeApp` 49, `:tools:replay` 4, `:wearApp` 18); `:app:lintDebug` & `:wearApp:lintDebug` **0 errors**; `:composeApp:compileKotlinIosSimulatorArm64` & `:composeApp:compileKotlinIosArm64` **0 errors**; `:wearApp` release APK **1.45 MB** (`1,516,625` bytes, `< 5 MB`), `:app` release APK (`-PbundleModel=true`) **49.74 MB** (`52,152,805` bytes); ZERO `INTERNET` permission in both merged release manifests.
- **Step 9 — Final Pre-Release Polish & Release Candidate Verification (2026-12-06)**:
  - **4-Language Settings & Privacy Localization Parity (`Localization.kt`, `CompanionFeaturesUi.kt`)**: Added 21 `AppStrings` keys (`settingsTitle`, `settingsAppearanceSection`, `settingsAppearanceTitle`, `settingsThemeDark`, `settingsThemeLight`, `settingsLanguageTitle`, `settingsSetupGuideTitle`, `settingsSetupGuideSubtitle`, `settingsOfflineGuarantee`, `settingsSyncedWatchCalibration`, `settingsExportHistoryTitle`, `settingsExportJson`, `settingsExportCsv`, `settingsExportReady`, `settingsExportGenerated`, `settingsOptInDiagnosticsTitle`, `settingsOptInDiagnosticsDesc`, `settingsDeleteAllData`, `settingsDeleteAllConfirm`, `settingsDeleteAllDone`, `settingsDone`) across English (`en`), Urdu RTL (`ur`), Hindi (`hi`), and Arabic RTL (`ar`), wired every literal in `PrivacyAndSettingsModal` (including RTL-aware chevrons), and added `SettingsLocalizationParityTest` verifying non-blank values, preserved format placeholders, and non-English translations across all 4 locales.
  - **Updated `docs/RELEASE_VERIFICATION_CHECKLIST.md`**: Refreshed test counts (`106/106`), R8 AAB/APK sizes, `FileProvider` (`com.namazcounter.fileprovider`) audit, and `97e4c9b` production-hardening notes.
  - **Verified Release Candidate Exit Gate**:
    - **106/106 unit tests passed** (0 failures, 0 errors, 0 skipped: `:shared:core-detection` 9, `:shared:core-prayer` 12, `:shared:core-data` 13, `:composeApp` 50, `:tools:replay` 4, `:wearApp` 18).
    - **R8 Release Artifacts**: `wearApp-release-unsigned.apk` **1.45 MB** (`1,516,625` bytes, `< 5 MB`), `wearApp-release.aab` **3.31 MB** (`3,471,436` bytes; Play `base = 1.26 MB`), `app-release.aab` **28.11 MB** (`29,479,717` bytes; `base = 20.11 MB`, `pose_model = 4.73 MB`), `app-release-unsigned.apk` (`-PbundleModel=true`) **49.74 MB** (`52,152,805` bytes).
    - **Manifests, Lint & iOS**: ZERO `INTERNET` / `ACCESS_NETWORK_STATE` in both `:app` and `:wearApp` merged release manifests; ZERO forbidden Wear permissions; `FileProvider` (`com.namazcounter.fileprovider`) & `specialUse` FGS intact; `:app:lintDebug`, `:wearApp:lintDebug`, and `:app:lintVitalRelease` **0 errors**; `:composeApp:compileKotlinIosSimulatorArm64` & `:composeApp:compileKotlinIosArm64` **0 errors**.
    - **ADB / On-Device Note**: No physical phone/watch or ADB emulator is available in this cloud build container; live device smoke tests (`:app:installDebug -PbundleModel=true`, `:wearApp:installDebug`) remain pending local physical-device QA.

## Constraints & Gotchas
- Asset packs are ignored by AGP during APK packaging; the `-PbundleModel=true` Gradle property switch enables direct inclusion of `pose_model/src/main/assets` into APK assets for sideloading/local debugging without duplicating assets in standard AAB bundle builds.
- Git repository initialized on `main` with remote `origin` (`git@github.com:abidapinjari/salahcounter.git`) using dedicated SSH deploy key `~/.ssh/salahcounter` (`core.sshCommand`).
- Kotlin cross-module smart-cast rule: nullable `val` properties declared in `:shared:*` modules must be bound to a local `val` before null-checked use in `:composeApp`.
- In `:tools:replay`, align Java `sourceCompatibility`/`targetCompatibility` with `JavaVersion.VERSION_17` to match Kotlin `JvmTarget.JVM_17` on JDK 21 hosts.
- `androidx.wear:wear:1.3.0` transitively pulls older `androidx.fragment:1.1.0`; declare `androidx.fragment:1.8.5` in `:wearApp` to satisfy `InvalidFragmentVersionForActivityResult` lint cleanly (R8 strips unused fragment classes in release).
- In `composeApp/src/androidMain/AndroidManifest.xml`, the three `tools:node="remove"` entries stripping transitive MediaPipe `datatransport` telemetry require `tools:ignore="MissingClass"` so `:app:lintDebug` passes with 0 errors; `:app/build.gradle.kts` declares `implementation(libs.androidx.core.ktx)` so `androidx.core.content.FileProvider` passes Android Lint cleanly.
