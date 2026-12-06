# Phase 8 — Apple Watch Feasibility Spike & Thin XCFramework Blueprint

**Gate Status**: **BLOCKED ON PHYSICAL APPLE WATCH HARDWARE + macOS/XCODE**  
**Date**: 2026-12-06  
**Strict Gate Policy**: Per Phase 8 instructions, `watchosArm64`, `watchosSimulatorArm64`, and `watchosDeviceArm64` targets have **NOT** been added to `:shared:core-detection`, `:shared:core-prayer`, or `:shared:core-data` yet because Step 1 (the 2-day physical Apple Watch spike across Series 4–8 and Series 9/10/Ultra 2 + App Review compliance check) cannot be executed in a Linux cloud build container.

---

## 1. Ready-to-Run 2-Day Physical Spike Kit (`watchosSpike/`)

Two standalone files are prepared in `watchosSpike/` (zero impact on existing Android, Wear OS, or iOS builds):
1. `watchosSpike/NamazSpikeWatchApp.swift` — SwiftUI watchOS 10+ spike app:
   - Starts `WKExtendedRuntimeSession` (`mindfulness` session type, 1-hour WatchKit limit).
   - Samples `CMMotionManager` at **25 Hz** (`deviceMotionUpdateInterval = 1.0 / 25.0`, `.xArbitraryZVertical`) on a dedicated serial `OperationQueue`.
   - Applies exact CoreMotion-to-Android canonical sign & unit conversion:
     - `gravity`: `-motion.gravity * 9.80665` (`m/s²`, flat face-up = `(0, 0, +9.81)`)
     - `linearAccel`: `-motion.userAcceleration * 9.80665` (`m/s²`)
     - `gyroscope`: `motion.rotationRate` (`rad/s`)
   - Tracks hardware-timestamped monotonic gaps (`motion.timestamp`), flags `WKExtendedRuntimeSessionErrorCode.exceededResourceLimits`, logs battery start/end & drain per 10 min, and exports `:tools:replay`-compatible `<uuid>.csv` + `<uuid>.meta.json` under `Documents/watchos_spike_recordings/`.
2. `watchosSpike/Info.plist.template` — Declares `WKBackgroundModes = ["mindfulness"]`, `NSMotionUsageDescription`, `WKRunsIndependentlyOfCompanionApp = true`, and zero HealthKit/Location/Network entitlements.

---

## 2. 2-Day Physical Spike Test Matrix & Go/No-Go Pass Criteria

Run on **both** target Apple Watch architectures using Xcode 16+ on macOS:
- **Cohort A (`watchosArm64` / `arm64_32`)**: Physical Apple Watch Series 4, 5, 6, 7, or 8.
- **Cohort B (`watchosDeviceArm64` / `arm64`)**: Physical Apple Watch Series 9, 10, or Ultra 2.

| # | Scenario (20 min each) | Architecture A (Series 4–8) | Architecture B (Series 9/10/Ultra 2) | Strict Pass Gate |
|---|---|---|---|---|
| 1 | **20-min Wrist-Down Always-On Display** (normal standing/sitting/praying with wrist lowered) | [ ] Pending | [ ] Pending | `exceededResourceLimits == false`, `gapsOver1Sec == 0`, `effectiveHz >= 22.0`, `drainPer10MinPct <= 2.5%` |
| 2 | **20-min Floor / Carpet Contact & Sajda Wrist-Flip** (repeated prostration cycles + carpet palm touches) | [ ] Pending | [ ] Pending | `exceededResourceLimits == false`, `gapsOver1Sec == 0`, `:tools:replay` runs exported CSV with `0` false extras |
| 3 | **Notification Banner & Incoming Call Mid-Sujood** (push notification + incoming phone call during active session) | [ ] Pending | [ ] Pending | Session either stays alive (`0` crash) or cleanly invokes `didInvalidateWith` (never silent drop; app records recovery checkpoint without `+1` phantom rakat) |
| 4 | **App Review Compliance Check (Guideline 2.5.4 / Background Modes)** | [ ] Pending | [ ] Pending | Confirm TestFlight / App Review acceptance of `WKBackgroundModes = mindfulness` for prayer mindfulness/focus tracking (zero HealthKit workout abuse!) |

### Retrieving & Replaying Spike Recordings
1. In Xcode -> **Window -> Devices and Simulators** -> select paired Apple Watch -> download container for `Namaz Spike` -> extract `AppData/Documents/watchos_spike_recordings/`.
2. Run our existing pure-JVM replay harness directly on the extracted recordings (already compatible with CoreMotion `-gravity` output):
   ```bash
   gradle :tools:replay:run --args="/path/to/watchos_spike_recordings"
   ```
3. Record exact measured telemetry in `MEMORY.md` and `HANDOFF.md`.

### Apple App Review Compliance Notes (`WKBackgroundModes = mindfulness`)
- **Why `mindfulness` (and NOT `HKWorkoutSession`)**: Apple strictly rejects using `HKWorkoutSession` for non-exercise activities (Guideline 2.5.4). `WKExtendedRuntimeSession` with `mindfulness` is specifically intended for focused contemplation/meditation/prayer sessions up to 1 hour without requesting HealthKit permissions.
- **Reviewer Notes to Include on Submission**: Explain that Islamic prayer (Salah) is a structured, quiet contemplative/mindfulness practice lasting 5–45 minutes; the extended runtime session allows the wrist-down screen to stay dark and silent (no distracting glances or wake-ups) while reading local CoreMotion tilt only (zero internet, zero HealthKit, zero audio/microphone).
- **Fallback Risk**: If Apple App Review rejects `mindfulness` background mode or if Series 4–8 triggers `WKExtendedRuntimeSessionErrorCode.exceededResourceLimits` under 25 Hz continuous motion polling, **STOP Phase 8B** and keep Apple Watch out of scope (or re-evaluate lower duty-cycle sampling) rather than shipping an unstable watchOS target.

---

## 3. Phase 8B Blueprint (Execute ONLY After Step 1 Spike Passes)

Once all 4 gates in Section 2 pass on physical hardware:

1. **Add watchOS Targets to Pure Shared KMP Modules** (using Kotlin `2.2.21` default hierarchy + `XCFramework`):
   - `:shared:core-detection/build.gradle.kts` & `:shared:core-prayer/build.gradle.kts`:
     - Add `watchosArm64()`, `watchosSimulatorArm64()`, `watchosDeviceArm64()` (pure stdlib, zero platform actuals needed).
   - `:shared:core-data/build.gradle.kts`:
     - Add `watchosArm64()`, `watchosSimulatorArm64()`, `watchosDeviceArm64()`.
     - Promote `src/iosMain/kotlin/com/namazcounter/platform/{AppPreferences.ios.kt, PlatformDateTime.ios.kt}` to `appleMain` (since `NSUserDefaults`, `NSDate`, and `NSDateFormatter` in `platform.Foundation` are identical across iOS and watchOS!).
     - Configure a thin static `XCFramework("NamazCoreWatch")` exporting ONLY `:shared:core-detection`, `:shared:core-prayer`, and `:shared:core-data` (NO Compose, NO MediaPipe, NO Camera):
       ```kotlin
       val xcf = XCFramework("NamazCoreWatch")
       listOf(watchosArm64(), watchosSimulatorArm64(), watchosDeviceArm64()).forEach { target ->
           target.binaries.framework {
               baseName = "NamazCoreWatch"
               isStatic = true
               export(project(":shared:core-detection"))
               export(project(":shared:core-prayer"))
               export(project(":shared:core-data"))
               xcf.add(this)
           }
       }
       ```
     - Build on macOS via `gradle :shared:core-data:assembleNamazCoreWatchReleaseXCFramework`.
2. **SwiftUI `watchApp` Target**:
   - Consumes `NamazCoreWatch.xcframework` directly (`WatchPrayerRecognitionEngine`, `CalibrationSession`, `WearSyncContracts`).
   - Reuses the proven `WKExtendedRuntimeSession` + 25 Hz `CMMotionManager` (`-gravity`, `-userAcceleration`, `rotationRate`) pipeline from `watchosSpike/NamazSpikeWatchApp.swift`.
   - Implements OLED-black W1–W8 screens with `TimelineView(.periodic)` low-bit Always-On face, `WKInterfaceDevice.current().play(...)` haptics, and `WCSession.default.transferUserInfo(...)` (durable completed sessions + `CorrectionEvent`s + `CalibrationProfile`) + best-effort `sendMessage(...)` (live mirror when reachable).
3. **iOS Companion Sync (`composeApp/src/iosMain/.../WatchSyncBridge.ios.kt`)**:
   - Replace the graceful no-op stub with `platform.WatchConnectivity.WCSession` (`WCSessionDelegateProtocol`) receiving `transferUserInfo` payloads (validated via `SessionSequenceDeduplicator` + `Sha256`) and wiring `AVSpeechSynthesizer` into `speakCoachPrompt()` / `stopCoachSpeech()`.
