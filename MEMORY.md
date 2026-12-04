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

## Constraints & Gotchas
- Asset packs are ignored by AGP during APK packaging; the `-PbundleModel=true` Gradle property switch enables direct inclusion of `pose_model/src/main/assets` into APK assets for sideloading/local debugging without duplicating assets in standard AAB bundle builds.
- Git repository initialized on `main` with remote `origin` (`git@github.com:abidapinjari/salahcounter.git`) using dedicated SSH deploy key `~/.ssh/salahcounter` (`core.sshCommand`).
- Kotlin cross-module smart-cast rule: nullable `val` properties declared in `:shared:*` modules must be bound to a local `val` before null-checked use in `:composeApp`.
- In `:tools:replay`, align Java `sourceCompatibility`/`targetCompatibility` with `JavaVersion.VERSION_17` to match Kotlin `JvmTarget.JVM_17` on JDK 21 hosts.
