# Phase 6/7 — Replay Tuning, Sensor Ablation & Release Verification Checklist

**Date**: 2026-12-06  
**Scope**: Release Candidate verification for Phone (`:app`, `com.namazcounter`, `versionCode = 2`) and standalone Wear OS (`:wearApp`, `com.namazcounter`, `versionCode = 100002`), including `97e4c9b` production-hardening fixes and Step 9 4-language Settings localization parity.  
**Verification Honesty Rule**: Automated build/unit/synthetic-replay checks executed in this cloud container are separated explicitly from physical-hardware, ADB on-device smoke checks, consented-cohort, and external-scholar gates that require physical Android/Wear OS hardware or human sign-off outside this container.

---

## 1. `:tools:replay` — Sensor Ablation, LOSO Cross-Validation & Permanent Regression Fixtures

### 1.1 Supported CLI Workflow (Consented Participant Recordings)
When consented Stage 1 / Stage 2 human participant `.csv` + `.meta.json` recordings (each tagged with `"participantId"`) are collected via Watch `DebugCsvRecorder`, run:

```bash
gradle :tools:replay:run --args="/path/to/consented_recordings_dir"
```

This executes:
1. Full 2×3 Rate × Sensor Ablation Matrix: `{50 Hz (1x), 25 Hz (2x)} × {Gravity, Gravity+LinAccel, Gravity+LinAccel+Gyro}`.
2. Zero-leakage Leave-One-Subject-Out (LOSO) cross-validation split strictly by `participantId` (10× penalty on false extra rakats vs misses, regularized tie-break toward production defaults `25° / 32° / 600 ms`).

### 1.2 Measured Deterministic Cohort & Edge-Case Results (Synthetic Cohort — Verified)
> **Status of Real Human Participant Field Cohort**: **PENDING** (0 real human `.csv` recordings currently present in repository). Per policy, `CalibratedAngularClassifier` production defaults (`entryThresholdDeg = 25°`, `exitThresholdDeg = 32°`, `minHoldMs = 600 ms`, `graceMs = 350 ms`) were **NOT** altered without held-out consented human participant LOSO evidence.

| Evaluation Suite (Synthetic / Deterministic) | Rate | Sensor Channels | Exact Matches | False Extras | Misses | Notes |
|---|---|---|---|---|---|---|
| 4-Participant Clean Cohort (`P01`–`P04`, Left/Right wrist, Crown L/R, Chest/Navel/Sides, brief-rise re-arm, ±5°–7° tilt noise) | 50 Hz | Gravity only | 4/4 (100%) | 0 | 0 | Clean prayer holds pass, but fails fidget rejection (see below) |
| 4-Participant Clean Cohort (`P01`–`P04`) | 50 Hz | Gravity + LinAccel | 4/4 (100%) | 0 | 0 | Rejects linear fidgets |
| 4-Participant Clean Cohort (`P01`–`P04`) | 50 Hz | Gravity + LinAccel + Gyro | 4/4 (100%) | 0 | 0 | Full 9-axis motion gating |
| 4-Participant Clean Cohort (`P01`–`P04`) | 25 Hz | Gravity only | 4/4 (100%) | 0 | 0 | 0.0% delta vs 50 Hz |
| 4-Participant Clean Cohort (`P01`–`P04`) | 25 Hz | Gravity + LinAccel | 4/4 (100%) | 0 | 0 | 0.0% delta vs 50 Hz |
| 4-Participant Clean Cohort (`P01`–`P04`) | 25 Hz | Gravity + LinAccel + Gyro | 4/4 (100%) | 0 | 0 | **Production default mode (25 Hz normal)** |
| 4-Fold Held-Out LOSO (`P01`–`P04`, 25 Hz) | 25 Hz | Gravity + LinAccel + Gyro | 4/4 (100%) | 0 | 0 | All 4 folds retain `25° / 32° / 600 ms` |
| Fixture: Violent Wrist Fidget During Qiyam/Sajda (`ReplayHarnessTest`) | 50 Hz | Gravity only vs 9-axis | 9-axis: **0 false extras** | Gravity-only: **1 false extra** | — | Proves `LinAccel + Gyro` calm-entry gate (`accelRms <= 2.4`, `gyroRms <= 2.2`) is required |
| Fixture: Sujood al-Tilawah (1 Sajda without Ruku) | 50 Hz | 9-axis | 0/0 rakats, 0 warnings | 0 | 0 | Permanently locked in `:tools:replay` |
| Fixture: Missed 2nd Sujood (Ruku -> Sajda 1 -> Qiyam) | 50 Hz | 9-axis | 0 rakats, `missedSujoodWarnings = 1`, `UNCERTAIN` | 0 | 0 | Permanently locked in `:tools:replay` |
| Fixture: Sensor Gap `> 1.0s` (2.5s freeze mid-Rakat 2) | 50 Hz | 9-axis | `gapEvents >= 1`, `UNCERTAIN`, `<= 1` rakat | 0 | — | Never promotes partial rakat on gap |
| Fixture: 20-Rakaat Taraweeh (10 × 2-Rakaat sets) | 25 Hz | 9-axis | 20/20 (10 sets × 2) | 0 | 0 | Zero drift across long session |

---

## 2. Wear OS Interruption & Endurance QA Checklist

| Checklist Item | Automated Deterministic Coverage (`WearInterruptionChecklistTest` / `WearPhase3BTest`) | Physical Wear OS Device Gate (Required Before Public GA) |
|---|---|---|
| Incoming call mid-Sujood (`onSessionInterrupted`) | **PASS** — opens W7 modal without promoting partial rakat (`completedRakats == 0`), persists `< 2h` checkpoint, cleanly resumes to W3 without phantom increment | **PENDING ON-DEVICE QA** — trigger real cellular/BT call mid-Sujood on Wear OS 4/5 watch; verify W7 resume & zero false `+1` |
| Bluetooth phone disconnect mid-prayer | **PASS** — standalone offline save + SHA-256 `SyncedSessionPayload` integrity verified; zero Watch interruption | **PENDING ON-DEVICE QA** — disable phone Bluetooth mid-prayer; verify Watch completes, saves locally, and syncs on reconnect |
| Touch-lock / palm-cover & hardware Back/Swipe | **PASS** — `BackHandler` disabled on W3, single-tap touch lock + press-and-hold unlock verified in controller & UI | **PENDING ON-DEVICE QA** — test sleeve/carpet contact and physical palm cover during Sajda on watch glass |
| 20-Rakaat Taraweeh (10 × 2-Rakaat sets) | **PASS** — 10 consecutive 2-Rakaat sets (`Next Set` checkpoints) produce exact 20 Rakaat with 0 drift | **PENDING ON-DEVICE QA** — complete full 20-Rakaat Taraweeh session in AOD mode on physical watch |
| 20-min AOD battery drain (`<= 2% / 10 min`) | **N/A (Hardware Telemetry)** — 25 Hz sampling (`maxReportLatencyUs = 0`), zero-allocation ring buffer, pure `#000000` OLED ambient face verified in code | **PENDING ON-DEVICE QA** — run 20-min dimmed AOD session via `adb shell dumpsys battery` on Wear OS watch; pass gate `<= 4%` total (`<= 2% / 10 min`) and `gapsOver1Sec == 0` |

---

## 3. Release Builds (R8/ProGuard), Size Budgets & Play Policy Audit

All release artifacts were built cleanly with R8 minification and resource shrinking (`gradle :app:bundleRelease :wearApp:bundleRelease :wearApp:assembleRelease` followed by `gradle :app:assembleRelease -PbundleModel=true`), plus `:app:lintVitalRelease`, `:app:lintDebug` (0 errors), `:wearApp:lintDebug` (0 errors), and both iOS targets (`compileKotlinIosSimulatorArm64`, `compileKotlinIosArm64`, 0 errors).

### 3.1 Measured Artifact Sizes
| Artifact | Measured Bytes | Measured Size | Budget / Notes |
|---|---|---|---|
| `wearApp/build/outputs/apk/release/wearApp-release-unsigned.apk` | `1,516,625` | **1.45 MB** | **PASS** (`< 5.00 MB` budget) |
| `wearApp/build/outputs/bundle/release/wearApp-release.aab` | `3,471,436` | **3.31 MB** | **PASS** (`base = 1.26 MB` Play delivery; `BUNDLE-METADATA = 2.03 MB` stripped by Play) |
| `app/build/outputs/bundle/release/app-release.aab` | `29,479,717` | **28.11 MB** | **PASS** (`base = 20.11 MB`, `pose_model = 4.73 MB` PAD pack, `BUNDLE-METADATA = 3.19 MB`) |
| `app/build/outputs/apk/release/app-release-unsigned.apk` (`-PbundleModel=true`) | `52,152,805` | **49.74 MB** | Multi-ABI universal sideload APK with bundled `pose_landmarker_lite.task` |

### 3.2 Merged Release Manifest, `FileProvider` & `97e4c9b` Hardening Audit
- **Phone (`:app`, `com.namazcounter`, `versionCode = 2`, `versionName = 1.0.0`, label `"Namaz Counter"` — 13 chars `<= 30`)**:
  - Permissions: `CAMERA`, `VIBRATE`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `com.namazcounter.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.
  - **ZERO** `INTERNET`, **ZERO** `ACCESS_NETWORK_STATE`, **ZERO** MediaPipe DataTransport telemetry components.
  - `PrayerSensorForegroundService`: `foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`.
  - **Offline History Share (`FileProvider`)**: `androidx.core.content.FileProvider` registered with `android:authorities="com.namazcounter.fileprovider"`, `android:exported="false"`, `android:grantUriPermissions="true"`, and `@xml/file_paths` (`files-path` for `exports/`) for zero-internet Android `ACTION_SEND` sharing of JSON/CSV exports.
- **Watch (`:wearApp`, `com.namazcounter`, `versionCode = 100002`, `versionName = 1.0.0-wear`, label `"Namaz Counter"`)**:
  - Features: `<uses-feature android:name="android.hardware.type.watch" />` + `com.google.android.wearable.standalone = true`.
  - Permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, `VIBRATE`, `com.namazcounter.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.
  - **ZERO** `INTERNET`, `HIGH_SAMPLING_RATE_SENSORS`, `BODY_SENSORS`, `LOCATION`, or `CAMERA`.
  - `WearPrayerSensorService`: `foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, `NotificationCompat.CATEGORY_SERVICE`, and 30s checkpoint heartbeat.
- **Production-Hardening Fixes Included (`97e4c9b` + Step 9 Polish)**:
  - Persistent Watch-sync `(sessionId, sequenceNumber)` deduplication and delete tombstones in `AppPreferences` preventing deleted Watch sessions from resurrecting on restart.
  - Re-entrant `PlatformLock` thread safety across `PrayerHistoryRepository` and `SessionAuditRepository`.
  - `UNCERTAIN` confidence preserved across W7 → W3 Resume into W4 Review; active/review/interruption Watch sessions shielded from remote launch/coach interrupts; W3 touch-lock persisted across Ambient wake.
  - W6 Calibration `keepScreenOn`, `"Change Fit / Hand Style"` escape from `SEPARATION_ERROR`, and immediate `/rakaat/config` publish/ingest.
  - Phone Review scrim/Back/Resume flow & separate raw vs live-HUD edit tracking; Watch 20s connected-node ID cache; cumulative Taraweeh set tracking; localized TTS & `MainActivity.onDestroy()` shutdown; clean Home header + full 4-language (`EN`, `AR-RTL`, `HI`, `UR-RTL`) Settings & Privacy localization parity.

### 3.3 Google Play Console `specialUse` FGS Declaration Copy (Ready to Paste)
- **Phone (`PrayerSensorForegroundService`)**:
  > Used exclusively while a user-initiated Islamic prayer counting session is active in Shirt Pocket, Trouser Pocket, or Prayer Mat mode with the phone screen turned off. Continuously reads on-device accelerometer/gravity/proximity sensors (zero internet, zero location, zero audio) so the user's prayer postures are tracked reliably without waking the screen. Displays a persistent notification and stops immediately when the user ends the session.
- **Watch (`WearPrayerSensorService`)**:
  > Used exclusively during a user-initiated standalone prayer session on Wear OS. Continuously samples on-device wrist IMU sensors (gravity, linear acceleration, and gyroscope at 25–50 Hz; zero internet, zero health/heart-rate/body sensors, zero location) to count completed Rakaat while the watch screen is dimmed in Ambient Mode. Displays an Ongoing Activity chip returning directly to the active session and releases all sensors and bounded wake locks immediately upon stop.

### 3.4 Unit Test Suite Summary
- **106 / 106 unit tests PASSING (0 failures, 0 errors, 0 skipped)** across all 6 suites (`105 / 105` from `97e4c9b` production-hardening + `1` new `SettingsLocalizationParityTest` in `:composeApp`):
  - `:shared:core-detection`: 9 tests
  - `:shared:core-prayer`: 12 tests
  - `:shared:core-data`: 13 tests
  - `:composeApp`: 50 tests (49 existing + 1 4-locale Settings localization parity test)
  - `:tools:replay`: 4 tests
  - `:wearApp`: 18 tests

### 3.5 Physical Device / ADB Smoke Check Status
- **Environment Note**: No physical Android phone, Wear OS watch, or ADB emulator is attached in this cloud build container, so `:app:installDebug -PbundleModel=true` and `:wearApp:installDebug` live smoke checks (app launch, Settings theme/language/guide rows, Export share sheet, W3 touch-lock Ambient wake, and W6 calibration) remain **PENDING ON-DEVICE QA** on physical hardware prior to Play Store GA.

---

## 4. Scholar Wording Review Sign-Off (EN / AR / HI / UR)

### 4.1 Internal Engineering Fiqh-Safety Copy Audit (Completed & Applied)
All edge-case copy in Phone (`Localization.kt`, `CompanionFeaturesUi.kt`) and Watch (`WearLocalization.kt`, `WearInterruptionAndSettingsScreens.kt`) was audited line by line and updated to ensure **zero prescriptive Fiqh rulings (no fatwas)**, grammatical accuracy (including Arabic feminine agreement in `countingDisclaimer`), and 4-language parity:

| Edge Case | EN | AR (RTL) | HI | UR (RTL) | Policy Check |
|---|---|---|---|---|---|
| **Ruku Not Detected (In-Session Banner)** | `⚠️ Ruku not detected in %d rakat(s) — verify & consult a scholar if unsure` | `⚠️ لم يُرصد الركوع في %d ركعة — يُرجى التحقق واستشارة أهل العلم عند الشك` | `⚠️ %d रकात में रुकू दर्ज नहीं हुआ — कृपया स्वयं जाँचें और संशय होने पर आलिम से पूछें` | `⚠️ %d رکعت میں رکوع ریکارڈ نہیں ہوا — خود تصدیق کریں اور شک ہو تو عالمِ دین سے رجوع کریں` | Non-prescriptive; directs user to own certainty & qualified scholar |
| **History Omission Badge (`sujudSahwNoted`)** | `⚠️ Ruku check noted` | `⚠️ تنبيه: تحقق من الركوع` *(replaced prescriptive `سجود السهو مطلوب`)* | `⚠️ रुकू जाँच दर्ज` | `⚠️ رکوع کی تصدیق درج` | Observational only; never states Sujud al-Sahw is mandatory |
| **Counting Aid Disclaimer (`countingDisclaimer`)** | `This is a counting aid and may miscount. You can correct it with +1 / −1.` | `هذه أداة مساعدة للعدّ وقد تخطئ. يمكنك التصحيح باستخدام +1 / −1.` *(fixed feminine agreement)* | `यह गिनती में सहायक है और गिनती गलत हो सकती है। आप +1 / −1 से इसे सुधार सकते हैं।` | `یہ گنتی میں مددگار ہے اور غلط گن سکتا ہے۔ آپ +1 / −1 سے اسے درست کر سکتے ہیں۔` | Humble & transparent |
| **Janazah Unsupported Note** | Localized (Phone + Watch) | Localized (Phone + Watch) | Localized (Phone + Watch) | Localized (Phone + Watch) | Explains technical reason (standing prayer without Ruku/Sajda) |
| **Masbuq Starting Offset** | Localized (`Masbuq Offset`) | Localized (`بداية المسبوق`) | Localized (`मसबूक़ शुरुआत`) | Localized (`مسبوق آغاز`) | Matches classical terminology |
| **Review Confidence Badges** | `✓ Confirmed` / `⚠️ Uncertain — Please verify count` | `✓ مؤكد` / `⚠️ غير مؤكد — يُرجى التحقق من العدد` | `✓ पुष्ट` / `⚠️ अनिश्चित — कृपया गिनती जाँचें` | `✓ تصدیق شدہ` / `⚠️ غیر یقینی — براہِ کرم گنتی کی تصدیق کریں` | Non-authoritative prompt |
| **Religious Aid Disclaimer (Phone Privacy & Watch W8)** | Localized (Phone + Watch W8) | Localized (Phone + Watch W8) | Localized (Phone + Watch W8) | Localized (Phone + Watch W8) | Explicitly defers Fiqh rulings to qualified scholars |
| **Settings & Privacy Modal (`PrivacyAndSettingsModal`)** | Localized (`AppStrings`, 21 keys) | Localized (RTL + flipped chevron) | Localized (Devanagari) | Localized (RTL + flipped chevron) | 100% 4-locale parity verified by `SettingsLocalizationParityTest` |

### 4.2 External Qualified Scholar Sign-Off Gate (Required Before Public GA)
- [ ] **English (EN)** — External qualified scholar review & sign-off
- [ ] **Arabic (AR-RTL)** — Native Arabic Islamic scholar review & sign-off
- [ ] **Hindi (HI)** — Native Hindi Islamic scholar review & sign-off
- [ ] **Urdu (UR-RTL)** — Native Urdu Islamic scholar review & sign-off
