package com.namazcounter.wear.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.namazcounter.domain.CalibrationSession
import com.namazcounter.domain.CalibrationSessionResult
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.Posture
import com.namazcounter.domain.PostureCalibrationResult
import com.namazcounter.domain.PostureLabel
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.SessionConfig
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WatchPrayerRecognitionEngine
import com.namazcounter.domain.WristSide
import com.namazcounter.wear.haptics.WearHapticEngine
import com.namazcounter.wear.session.WearCalibrationRecord
import com.namazcounter.wear.session.WearSessionUiState
import java.util.concurrent.atomic.AtomicBoolean

private enum class CalibrationStage {
    SETUP,
    CAPTURE_HOLD,
    SEPARATION_ERROR,
    GUIDED_2_RAKAAH_CHECK,
}

private val CALIBRATION_POSTURES = listOf(
    Posture.QIYAM,
    Posture.RUKU,
    Posture.SAJDA,
    Posture.JALSA,
)

/**
 * W6: Guided Calibration Wizard on pure `#000000` OLED canvas.
 * - Step 1: Wrist (Left/Right), Crown (Left/Right), Hand Style (Folded Chest / Folded Navel / Arms-at-Sides).
 * - Step 2: 4 × 6–8s live IMU posture holds wired directly to [CalibrationSession] with 2s entry trim,
 *   stillness noise rejection retry, and `< 20°` pairwise separation gate warning.
 * - Step 3: 2-Rakaah guided check verifying live [WatchPrayerRecognitionEngine] on the calibrated anchors.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun WearCalibrationScreen(
    state: WearSessionUiState,
    onSaveCalibration: (WearCalibrationRecord) -> Unit,
    onCancel: () -> Unit,
    onCalibrationActiveChanged: (Boolean) -> Unit = {},
) {
    val strings = LocalWearStrings.current
    val context = LocalContext.current

    var wrist by remember { mutableStateOf(state.wristSide) }
    var crown by remember { mutableStateOf(state.crownOrientation) }
    var handStyle by remember { mutableStateOf(state.handStyle) }

    var stage by remember { mutableStateOf(CalibrationStage.SETUP) }
    var postureIndex by remember { mutableIntStateOf(0) }
    var isHolding by remember { mutableStateOf(false) }
    var holdElapsedMs by remember { mutableLongStateOf(0L) }
    var holdInTrim by remember { mutableStateOf(true) }
    var holdError by remember { mutableStateOf<String?>(null) }

    var separationWarning by remember { mutableStateOf<String?>(null) }
    var readyAnchors by remember { mutableStateOf<WatchPostureAnchors?>(null) }
    var readyMinSepDeg by remember { mutableStateOf(0f) }

    // 2-Rakaah guided check live state
    var checkCompletedRakats by remember { mutableIntStateOf(0) }
    var checkCurrentPosture by remember { mutableStateOf(PostureLabel.UNKNOWN) }

    val calibrationSession = remember(wrist, crown, handStyle) {
        CalibrationSession(
            wrist = wrist,
            crown = crown,
            handStyle = handStyle,
        )
    }

    // Live IMU listener active during CAPTURE_HOLD (while isHolding) and GUIDED_2_RAKAAH_CHECK
    val needsLiveSensors = (stage == CalibrationStage.CAPTURE_HOLD && isHolding) ||
        stage == CalibrationStage.GUIDED_2_RAKAAH_CHECK

    DisposableEffect(needsLiveSensors) {
        onCalibrationActiveChanged(needsLiveSensors)
        onDispose { onCalibrationActiveChanged(false) }
    }

    // Prevent Watch display from timing out mid-hold or during the 2-Rakaah guided check
    val view = LocalView.current
    DisposableEffect(view, needsLiveSensors) {
        val previousKeepScreenOn = view.keepScreenOn
        if (needsLiveSensors) {
            view.keepScreenOn = true
        }
        onDispose {
            view.keepScreenOn = previousKeepScreenOn
        }
    }

    DisposableEffect(needsLiveSensors, stage, postureIndex, readyAnchors, wrist, crown, handStyle) {
        if (!needsLiveSensors) {
            onDispose { }
        } else {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val gSensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (sm == null || gSensor == null) {
                holdError = strings.sensorMissingError
                isHolding = false
                onDispose { }
            } else {
                val mainHandler = Handler(Looper.getMainLooper())
                val sensorThread = HandlerThread("WearCalibrationSensorThread", Process.THREAD_PRIORITY_MORE_FAVORABLE).apply {
                    start()
                }
                val bgHandler = Handler(sensorThread.looper)

                val disposed = AtomicBoolean(false)
                var gx = 0f; var gy = 9.81f; var gz = 0f
                var ax = 0f; var ay = 0f; var az = 0f
                var wx = 0f; var wy = 0f; var wz = 0f
                var gravityInit = false
                var lastUiProgressPostMs = 0L
                val hasGravity = gSensor.type == Sensor.TYPE_GRAVITY

                val checkEngine = if (stage == CalibrationStage.GUIDED_2_RAKAAH_CHECK && readyAnchors != null) {
                    WatchPrayerRecognitionEngine(
                        config = SessionConfig(
                            prayer = Prayer("cal_check", "Calibration Check", 2),
                            captureSource = CaptureSource.WATCH_WRIST,
                            wristSide = wrist,
                            crownOrientation = crown,
                            handStyle = handStyle,
                        ),
                        anchors = readyAnchors!!,
                    )
                } else {
                    null
                }

                if (stage == CalibrationStage.CAPTURE_HOLD && isHolding) {
                    val targetPosture = CALIBRATION_POSTURES[postureIndex]
                    val nowMs = SystemClock.elapsedRealtimeNanos() / 1_000_000L
                    calibrationSession.startPosture(targetPosture, nowMs)
                }

                var holdFinishedOnBg = false

                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        if (disposed.get()) return
                        when (event.sensor.type) {
                            Sensor.TYPE_LINEAR_ACCELERATION -> {
                                ax = event.values[0]; ay = event.values[1]; az = event.values[2]
                                return
                            }
                            Sensor.TYPE_GYROSCOPE -> {
                                wx = event.values[0]; wy = event.values[1]; wz = event.values[2]
                                return
                            }
                            Sensor.TYPE_GRAVITY -> {
                                gx = event.values[0]; gy = event.values[1]; gz = event.values[2]
                            }
                            Sensor.TYPE_ACCELEROMETER -> {
                                if (hasGravity) return
                                if (!gravityInit) {
                                    gx = event.values[0]; gy = event.values[1]; gz = event.values[2]
                                    gravityInit = true
                                } else {
                                    gx = 0.8f * gx + 0.2f * event.values[0]
                                    gy = 0.8f * gy + 0.2f * event.values[1]
                                    gz = 0.8f * gz + 0.2f * event.values[2]
                                }
                            }
                            else -> return
                        }

                        val nowMs = SystemClock.elapsedRealtimeNanos() / 1_000_000L

                        if (stage == CalibrationStage.CAPTURE_HOLD && !holdFinishedOnBg) {
                            val status = calibrationSession.addSample(
                                gx = gx, gy = gy, gz = gz,
                                ax = ax, ay = ay, az = az,
                                wx = wx, wy = wy, wz = wz,
                                nowMs = nowMs,
                            )

                            if (nowMs - lastUiProgressPostMs >= 100L || status.elapsedMs >= 7_000L) {
                                lastUiProgressPostMs = nowMs
                                val elapsedSnapshot = status.elapsedMs
                                val trimSnapshot = status.inEntryTrim
                                mainHandler.post {
                                    if (!disposed.get()) {
                                        holdElapsedMs = elapsedSnapshot
                                        holdInTrim = trimSnapshot
                                    }
                                }
                            }

                            // Complete once 7s hold (within 6-8s window) is reached
                            if (status.elapsedMs >= 7_000L) {
                                holdFinishedOnBg = true
                                val res = calibrationSession.finishPosture(nowMs)
                                val finalResult = if (res is PostureCalibrationResult.Accepted &&
                                    postureIndex + 1 >= CALIBRATION_POSTURES.size
                                ) {
                                    calibrationSession.finalize()
                                } else {
                                    null
                                }
                                mainHandler.post {
                                    if (disposed.get()) return@post
                                    isHolding = false
                                    when (res) {
                                        is PostureCalibrationResult.Accepted -> {
                                            holdError = null
                                            WearHapticEngine.vibratePattern(context, WearHapticEngine.calibrationAcceptWaveform())
                                            if (postureIndex + 1 < CALIBRATION_POSTURES.size) {
                                                postureIndex += 1
                                                holdElapsedMs = 0L
                                            } else {
                                                when (finalResult) {
                                                    is CalibrationSessionResult.Ready -> {
                                                        readyAnchors = finalResult.anchors
                                                        readyMinSepDeg = finalResult.minPairSeparationDeg
                                                        checkCompletedRakats = 0
                                                        checkCurrentPosture = PostureLabel.UNKNOWN
                                                        stage = CalibrationStage.GUIDED_2_RAKAAH_CHECK
                                                    }
                                                    is CalibrationSessionResult.Rejected -> {
                                                        WearHapticEngine.vibratePattern(
                                                            context,
                                                            WearHapticEngine.calibrationRejectWaveform(),
                                                        )
                                                        separationWarning = finalResult.reason
                                                        stage = CalibrationStage.SEPARATION_ERROR
                                                    }
                                                    null -> Unit
                                                }
                                            }
                                        }
                                        is PostureCalibrationResult.Rejected -> {
                                            WearHapticEngine.vibratePattern(
                                                context,
                                                WearHapticEngine.calibrationRejectWaveform(),
                                            )
                                            holdError = res.reason
                                            holdElapsedMs = 0L
                                        }
                                    }
                                }
                            }
                        } else if (stage == CalibrationStage.GUIDED_2_RAKAAH_CHECK && checkEngine != null) {
                            val step = checkEngine.processSample(
                                gx = gx, gy = gy, gz = gz,
                                ax = ax, ay = ay, az = az,
                                wx = wx, wy = wy, wz = wz,
                                nowMs = nowMs,
                            )
                            val completed = step.snapshot.counter.completed
                            val stableLabel = step.snapshot.stableLabel
                            val rakatJustDone = step.rakatCompleted
                            if (rakatJustDone || step.postureChanged || nowMs - lastUiProgressPostMs >= 150L) {
                                lastUiProgressPostMs = nowMs
                                mainHandler.post {
                                    if (!disposed.get()) {
                                        checkCompletedRakats = completed
                                        checkCurrentPosture = stableLabel
                                        if (rakatJustDone) {
                                            WearHapticEngine.vibratePattern(context, WearHapticEngine.calibrationAcceptWaveform())
                                        }
                                    }
                                }
                            }
                        }
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }

                val periodUs = 20_000 // 50 Hz calibration sampling on background HandlerThread
                sm.registerListener(listener, gSensor, periodUs, 0, bgHandler)
                sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.let {
                    sm.registerListener(listener, it, periodUs, 0, bgHandler)
                }
                sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
                    sm.registerListener(listener, it, periodUs, 0, bgHandler)
                }

                onDispose {
                    disposed.set(true)
                    mainHandler.removeCallbacksAndMessages(null)
                    sm.unregisterListener(listener)
                    sensorThread.quitSafely()
                }
            }
        }
    }

    when (stage) {
        CalibrationStage.SETUP -> {
            val listState = rememberScalingLazyListState()
            val focusRequester = rememberActiveFocusRequester()

            Scaffold(
                timeText = { TimeText() },
                positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
                modifier = Modifier
                    .fillMaxSize()
                    .background(WearPalette.OledBlack),
            ) {
                ScalingLazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .rotaryScrollable(
                            behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                            focusRequester = focusRequester,
                        )
                        .padding(horizontal = 8.dp),
                    state = listState,
                    autoCentering = AutoCenteringParams(itemIndex = 1),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item {
                        ListHeader {
                            Text(
                                text = "${strings.calibrationTitle} • ${strings.stepSetup}",
                                style = MaterialTheme.typography.title3,
                                color = WearPalette.CyanPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Wrist Left / Right
                    item {
                        Chip(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("w6_wrist_chip"),
                            onClick = {
                                wrist = if (wrist == WristSide.LEFT) WristSide.RIGHT else WristSide.LEFT
                            },
                            colors = ChipDefaults.secondaryChipColors(backgroundColor = WearPalette.SurfaceDark),
                            label = { Text("${strings.wristLabel}: ${strings.wristName(wrist)}", maxLines = 1) },
                        )
                    }

                    // Crown Left / Right
                    item {
                        Chip(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("w6_crown_chip"),
                            onClick = {
                                crown = if (crown == CrownOrientation.CROWN_RIGHT) {
                                    CrownOrientation.CROWN_LEFT
                                } else {
                                    CrownOrientation.CROWN_RIGHT
                                }
                            },
                            colors = ChipDefaults.secondaryChipColors(backgroundColor = WearPalette.SurfaceDark),
                            label = { Text("${strings.crownLabel}: ${strings.crownName(crown)}", maxLines = 1) },
                        )
                    }

                    // Hand style: Folded Chest / Folded Navel / Arms-at-Sides
                    item {
                        Chip(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("w6_hand_style_chip"),
                            onClick = {
                                handStyle = when (handStyle) {
                                    PrayerHandStyle.FOLDED_CHEST -> PrayerHandStyle.FOLDED_NAVEL
                                    PrayerHandStyle.FOLDED_NAVEL -> PrayerHandStyle.HANDS_AT_SIDES
                                    PrayerHandStyle.HANDS_AT_SIDES -> PrayerHandStyle.FOLDED_CHEST
                                }
                            },
                            colors = ChipDefaults.secondaryChipColors(backgroundColor = WearPalette.SurfaceDark),
                            label = { Text(strings.handStyleLabel, maxLines = 1) },
                            secondaryLabel = {
                                Text(
                                    text = strings.handStyleName(handStyle),
                                    color = WearPalette.CyanPrimary,
                                    maxLines = 1,
                                )
                            },
                        )
                    }

                    // Next -> 4-posture hold captures
                    item {
                        Chip(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("w6_begin_holds_button"),
                            onClick = {
                                calibrationSession.reset()
                                postureIndex = 0
                                holdError = null
                                holdElapsedMs = 0L
                                isHolding = false
                                stage = CalibrationStage.CAPTURE_HOLD
                            },
                            colors = ChipDefaults.primaryChipColors(
                                backgroundColor = WearPalette.CyanPrimary,
                                contentColor = WearPalette.OledBlack,
                            ),
                            label = {
                                Text(
                                    text = strings.nextLabel,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            },
                        )
                    }
                }
            }
        }

        CalibrationStage.CAPTURE_HOLD -> {
            val posture = CALIBRATION_POSTURES[postureIndex]
            val sec = (holdElapsedMs / 1_000L).coerceIn(0L, 7L)

            Scaffold(
                timeText = { TimeText() },
                modifier = Modifier
                    .fillMaxSize()
                    .background(WearPalette.OledBlack),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${strings.ltrToken("${postureIndex + 1}/4")} • ${strings.postureName(posture)}",
                            style = MaterialTheme.typography.title3,
                            color = WearPalette.CyanPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = strings.holdStillPrompt,
                            style = MaterialTheme.typography.caption3,
                            color = WearPalette.TextSecondary,
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (isHolding) {
                            Text(
                                text = strings.ltrToken("${sec}${strings.secondsShort} / 7${strings.secondsShort}"),
                                fontSize = 30.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (holdInTrim) WearPalette.WarningAmber else WearPalette.CompletedEmerald,
                                modifier = Modifier.testTag("w6_hold_timer"),
                            )
                            Text(
                                text = if (holdInTrim) strings.settlingEntryTrim else strings.capturingStill,
                                style = MaterialTheme.typography.caption3,
                                color = WearPalette.TextSecondary,
                            )
                        } else if (holdError != null) {
                            Text(
                                text = holdError ?: "",
                                style = MaterialTheme.typography.caption3,
                                color = WearPalette.WarningAmber,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("w6_hold_error"),
                            )
                        } else {
                            Text(
                                text = strings.postureName(posture),
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = WearPalette.TextPrimary,
                            )
                        }
                    }

                    Chip(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("w6_hold_action_button"),
                        enabled = !isHolding,
                        onClick = {
                            holdError = null
                            holdElapsedMs = 0L
                            holdInTrim = true
                            isHolding = true
                        },
                        colors = ChipDefaults.primaryChipColors(
                            backgroundColor = if (holdError != null) WearPalette.WarningAmber else WearPalette.CompletedEmerald,
                            contentColor = WearPalette.OledBlack,
                        ),
                        label = {
                            Text(
                                text = if (holdError != null) strings.retryPosture else strings.startHoldLabel,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                    )
                }
            }
        }

        CalibrationStage.SEPARATION_ERROR -> {
            val listState = rememberScalingLazyListState()
            val focusRequester = rememberActiveFocusRequester()

            Scaffold(
                timeText = { TimeText() },
                positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
                modifier = Modifier
                    .fillMaxSize()
                    .background(WearPalette.OledBlack),
            ) {
                ScalingLazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .rotaryScrollable(
                            behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                            focusRequester = focusRequester,
                        )
                        .padding(horizontal = 10.dp),
                    state = listState,
                    autoCentering = AutoCenteringParams(itemIndex = 1),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item {
                        Text(
                            text = strings.separationTooClose,
                            style = MaterialTheme.typography.title3,
                            color = WearPalette.WarningAmber,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("w6_separation_warning"),
                        )
                    }
                    item {
                        Text(
                            text = separationWarning.orEmpty(),
                            style = MaterialTheme.typography.caption3,
                            color = WearPalette.TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        Chip(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("w6_retry_all_button"),
                            onClick = {
                                calibrationSession.reset()
                                postureIndex = 0
                                holdError = null
                                separationWarning = null
                                stage = CalibrationStage.CAPTURE_HOLD
                            },
                            colors = ChipDefaults.primaryChipColors(
                                backgroundColor = WearPalette.CyanPrimary,
                                contentColor = WearPalette.OledBlack,
                            ),
                            label = {
                                Text(
                                    text = strings.retryPosture,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            },
                        )
                    }
                    item {
                        Chip(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("w6_change_fit_button"),
                            onClick = {
                                calibrationSession.reset()
                                postureIndex = 0
                                holdError = null
                                holdElapsedMs = 0L
                                isHolding = false
                                separationWarning = null
                                stage = CalibrationStage.SETUP
                            },
                            colors = ChipDefaults.secondaryChipColors(
                                backgroundColor = WearPalette.SurfaceDark,
                                contentColor = WearPalette.TextPrimary,
                            ),
                            label = {
                                Text(
                                    text = strings.changeFitHandStyle,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            },
                        )
                    }
                }
            }
        }

        CalibrationStage.GUIDED_2_RAKAAH_CHECK -> {
            Scaffold(
                timeText = { TimeText() },
                modifier = Modifier
                    .fillMaxSize()
                    .background(WearPalette.OledBlack),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = strings.guidedCheckTitle,
                            style = MaterialTheme.typography.title3,
                            color = WearPalette.CompletedEmerald,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${strings.calibratedBadge}: ${strings.ltrToken("${readyMinSepDeg.toInt()}°")}",
                            style = MaterialTheme.typography.caption3,
                            color = WearPalette.TextSecondary,
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = strings.ltrToken("$checkCompletedRakats / 2"),
                            fontSize = 34.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (checkCompletedRakats >= 2) WearPalette.CompletedEmerald else WearPalette.TextPrimary,
                            modifier = Modifier.testTag("w6_guided_check_count"),
                        )
                        Text(
                            text = if (checkCurrentPosture == PostureLabel.UNKNOWN) {
                                strings.guidedCheckHint
                            } else {
                                strings.postureLabel(checkCurrentPosture)
                            },
                            style = MaterialTheme.typography.caption3,
                            color = WearPalette.TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }

                    Chip(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("w6_save_calibration_button"),
                        onClick = {
                            val anchors = readyAnchors
                            if (anchors != null) {
                                WearHapticEngine.vibratePattern(context, WearHapticEngine.savedConfirmWaveform())
                                onSaveCalibration(
                                    WearCalibrationRecord(
                                        anchors = anchors,
                                        wristSide = wrist,
                                        crownOrientation = crown,
                                        minPairSeparationDeg = readyMinSepDeg,
                                        calibratedAtMs = System.currentTimeMillis(),
                                    ),
                                )
                            } else {
                                onCancel()
                            }
                        },
                        colors = ChipDefaults.primaryChipColors(
                            backgroundColor = WearPalette.CompletedEmerald,
                            contentColor = WearPalette.OledBlack,
                        ),
                        label = {
                            Text(
                                text = if (checkCompletedRakats >= 2) {
                                    strings.finishSaveCalibration
                                } else {
                                    strings.skipCheckSave
                                },
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                    )
                }
            }
        }
    }
}
