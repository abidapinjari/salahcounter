# Namaz Rakat Counter — Product & Technical Plan

A Kotlin Multiplatform (Android + iOS) app that uses the live camera to recognise the postures of salah, count completed rakats, and check the count against the prayer the user selected (e.g. Dhuhr = 4).

> **Important framing.** This is a counting *aid*. Camera-based counting will never be 100% accurate, and the app should say so. Content and wording about prayer rules must be reviewed by a qualified scholar before release.

---

## 1. Goals and non-goals

**Goals**
- Live camera detection of salah postures: Qiyam, Ruku, Sajda, Jalsa (sitting).
- Live rakat counter shown during prayer, e.g. `2 / 4`.
- Compare detected rakats with the expected rakats of the chosen prayer; show Matched / Fewer / Extra.
- Everything on-device: no video leaves the phone, no video is stored.
- Android and iOS from one shared codebase (logic + UI).

**Non-goals (v1)**
- Judging correctness of recitation, wudu, or validity of the prayer.
- Detecting the taslim (head turn) reliably — treated as optional.
- Multi-person / congregation tracking (v2).

---

## 2. Prayer catalogue (expected rakats)

| Prayer | Fard | Notes |
|---|---|---|
| Fajr | 2 | Sunnah 2 before |
| Dhuhr | 4 | Sunnah 4 before, 2 after |
| Asr | 4 | |
| Maghrib | 3 | Sunnah 2 after |
| Isha | 4 | Sunnah 2 after, then Witr 3 |
| Jumu'ah | 2 | |
| Witr | 3 | |
| Tahajjud / Nafl | 2 (repeatable) | |
| Custom | 1–12 | user-defined |

Madhhab differences (e.g. Sunnah counts, Witr style) are handled by a **settings profile** (Hanafi / Shafi'i / Maliki / Hanbali / Ja'fari) that changes the catalogue — scholar-reviewed.

**"Current namaz" auto-select:** compute prayer times from location (Adhan-style calculation library, method selectable: MWL, ISNA, Karachi, Umm al-Qura, etc.) and pre-select the current/next prayer; user can always override.

---

## 3. How detection works

```
Camera frame ─► Pose estimator (33 body landmarks) ─► PostureClassifier ─► PostureStabilizer ─► RakatCounter ─► UI
   (platform)        MediaPipe / Vision              (geometry rules)     (debounce/hysteresis)   (state machine)
```

1. **Pose estimation (platform code, `expect/actual`)**
   - Android: CameraX + MediaPipe `PoseLandmarker` (LIVE_STREAM).
   - iOS: AVFoundation + Vision `VNDetectHumanBodyPoseRequest` (or MediaPipe iOS), mapped to the same 33-landmark `PoseFrame`.
2. **PostureClassifier (shared, pure Kotlin).** Scale-free geometry using torso length as the unit:
   - torso angle from vertical (shoulder-mid → hip-mid)
   - hip-to-ankle height ÷ torso length (tells "standing" from "low/sitting")
   - Standing + upright → Qiyam; standing + bent ≥ ~60° → Ruku; low + upright → Jalsa; low + bent / head below shoulders → Sajda.
3. **PostureStabilizer.** A posture must persist ≥ ~400 ms before it counts; short `UNKNOWN` gaps (occlusion by cloth, blur) are ignored for ~1.2 s.
4. **RakatCounter (state machine).**
   - A rakat = **two sajdas**. It is counted when the second sajda ends (user rises/sits).
   - Tracks ruku per rakat; warns if a rakat finished with no ruku seen (could be camera miss).
   - State: `WAITING → IN_PROGRESS → TARGET_REACHED → OVERSHOOT`.
   - Match logic: `completed == target` → Matched; `> target` → "Extra rakat" warning (possible sajdat as-sahw hint); `< target` → progress.
5. **Upgrade path (v1.1+): learned classifier.** Replace the rules with a small temporal model (1D-CNN/LSTM over the last ~2 s of landmarks) trained on collected, consented, anonymised pose data. The `PostureClassifier` interface stays the same.

### Camera setup guidance (shown in onboarding)
- Prop the phone ~2–3 m away, **side-on or ~45°** to the prayer direction; whole body in frame.
- Good, even light; avoid strong backlight; plain background.
- One person in frame (v1).
- Front/back camera toggle.

---

## 4. Edge cases the design must cover
- Praying **seated on a chair / on the floor** (illness, disability) — dedicated "Seated mode" using head/torso inclination only.
- Women's and men's postures differ slightly; thresholds are tolerant, per-user calibration available.
- Loose clothing hides joints → landmark visibility gating + `UNKNOWN` grace.
- Person leaves frame → pause session, resume when back.
- Masbuq (joined late) → manual "start from rakat N".
- Forgotten/extra rakat → manual `+1 / −1` correction buttons.
- Sajdat as-sahw, sajdat at-tilawah → tagged but not counted as rakats (v2).
- Low light, low-end devices → adaptive frame rate (10–30 fps), lite model.
- Phone calls / app backgrounding → session auto-pauses.

---

## 5. Features

**Core (v1)**
- Prayer picker (+ auto-suggest by time), live camera, big rakat counter, posture chip, sajda indicator, match status, warnings, manual correction, reset.
- Voice/haptic cue on each completed rakat (optional; useful because the user can't look at the screen while praying).
- Onboarding with camera-placement guide + permission rationale.
- Settings: madhhab profile, camera choice, sensitivity, language, sound/haptics, seated mode, keep-screen-on.

**v1.1**
- Prayer history & streaks (SQLDelight local DB), per-day view, export.
- Calibration step (stand, bow, prostrate once) to personalise thresholds.
- Localisation: English, Arabic (RTL), Urdu (RTL), Hindi, Bengali, Turkish, Indonesian, Malay.
- Accessibility: TalkBack/VoiceOver labels, large text, high contrast.

**v2**
- Learned temporal model, congregation mode, Qibla compass overlay, Apple Watch / Wear OS haptics, widgets.

---

## 6. Architecture

```
composeApp/
  commonMain/
    domain/    Models, PostureClassifier, PostureStabilizer, RakatCounter, PrayerSession
    ui/        App, PrayerPicker, SessionScreen   (Compose Multiplatform + Material 3)
    platform/  expect CameraPoseView
  androidMain/ CameraX + MediaPipe actual, MainActivity
  iosMain/     Vision/AVFoundation actual, MainViewController
  commonTest/  unit tests (counter, classifier)
```
- UI: Compose Multiplatform. State: `StateFlow` in `PrayerSession`; add ViewModel/Koin when persistence is introduced.
- DI: Koin (v1.1). Storage: SQLDelight + multiplatform-settings. Time/prayer times: kotlinx-datetime + Adhan port.
- No network permission in v1 → strong privacy story.

---

## 7. Privacy, security, compliance
- 100% on-device inference; frames never stored or uploaded; only integer counters persisted.
- Camera permission rationale shown before the system prompt.
- Privacy policy + App Store privacy label ("Data not collected").
- Optional opt-in anonymous pose-landmark contribution (no images) for model training — off by default.
- Release builds: R8/ProGuard, signed bundles, dependency scanning.

---

## 8. Quality and testing
- **Unit tests (shared):** state machine sequences (2/3/4 rakat, overshoot, missing ruku, jitter), classifier on synthetic skeletons.
- **Replay tests:** recorded landmark streams (JSON) replayed through the whole pipeline in CI.
- **Field test matrix:** ≥ 30 people, mixed gender/age/clothing/body type, 3 lighting conditions, 3 camera angles, 5 device tiers. Target: ≥ 95% correct rakat count per prayer, false-start < 1/hr idle.
- **Metrics logged locally (debug builds):** FPS, latency, landmark visibility, posture confusion matrix.
- **CI/CD:** GitHub Actions — build, test, lint (detekt/ktlint), Android bundle, iOS framework; Fastlane for store uploads.

---

## 9. Release
- Play Store (AAB, internal → closed → production) and App Store (TestFlight → review).
- Store listing: be explicit that it is an assistive counter and may miscount.
- Crash reporting that sends no personal data (opt-in).

---

## 10. Milestones
| # | Deliverable | Est. |
|---|---|---|
| M0 | Project scaffold, domain logic, tests *(delivered here)* | done |
| M1 | Android camera + MediaPipe on real device, threshold tuning | 1–2 wk |
| M2 | iOS Vision pipeline | 1–2 wk |
| M3 | Prayer times auto-select, settings, onboarding, haptics | 1–2 wk |
| M4 | History DB, localisation, accessibility | 2 wk |
| M5 | Field testing + scholar review + model improvements | 3–4 wk |
| M6 | Store release | 1–2 wk |

---

## 11. Risks
| Risk | Mitigation |
|---|---|
| Rule-based thresholds fail on some bodies/angles | Calibration step; learned model in v1.1 |
| Sajda hidden when camera is front-on | Onboarding angle guide; side-on detection check |
| Battery/thermal | Lite model, frame throttling, auto-stop after prayer |
| Religious sensitivity | Scholar review; neutral, respectful UI; no judgement of validity |
| iOS/Android landmark differences | Normalise to one 33-landmark schema in platform layer |
