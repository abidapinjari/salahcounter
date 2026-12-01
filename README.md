# Namaz Rakat Counter (Kotlin Multiplatform)

Counts rakats from the live camera and compares them with the prayer you pick (Fajr 2, Dhuhr 4, Maghrib 3 ...).
See `PLAN.md` for the full product and technical plan.

## Status (be honest about this)

| Part | State |
|---|---|
| Posture classifier, stabilizer, rakat counter, session | Written + unit tests (`commonTest`). **Compiled and verified (21 unit tests passing)** |
| Compose UI (onboarding, prayer picker, live counter, +1/-1, reset) | Written, **compiled successfully** |
| Android camera (CameraX + MediaPipe PoseLandmarker) | Written and compiles into debug APK, requires device testing with model asset |
| iOS camera (Vision) | **Not implemented**, shows a notice (milestone M2) |
| Haptics/voice, prayer-time auto-select, history, settings, localisation | Not implemented (see plan M3/M4) |

Thresholds in `PostureClassifier` are first guesses and must be tuned on real recordings.
This is **not production ready** until M1 to M5 in the plan are done (device tuning, field tests, scholar review).

## Build modes

- Play (AAB):    `./gradlew :composeApp:bundleRelease`
- Sideload (APK): `./gradlew :composeApp:assembleRelease -PbundleModel=true`   (use `assembleDebug -PbundleModel=true` for debug)
- Note that asset packs are ignored in APK builds, which is why the flag exists.

## Setup

1. Open the folder in Android Studio (Ladybug or newer) with JDK 17.
2. Download the MediaPipe model `pose_landmarker_lite.task` (from the MediaPipe Pose Landmarker docs) and put it in
   `composeApp/src/androidMain/assets/`.
3. Run the `composeApp` Android configuration on a real device.
4. Tests: `./gradlew :composeApp:testDebugUnitTest` (or `allTests`).
5. iOS: needs a Mac with Xcode and an iosApp wrapper project that embeds the `ComposeApp` framework and calls `MainViewController()`.

## Camera placement
Phone 2-3 m away, side-on or about 45 degrees, whole body visible, even light, one person.

## How counting works
Camera frame -> 33 landmarks -> posture (Qiyam / Ruku / Sajda / Jalsa) -> debounce -> a rakat is counted when its
second sajda ends. Matched / fewer / extra is shown against the selected prayer.
