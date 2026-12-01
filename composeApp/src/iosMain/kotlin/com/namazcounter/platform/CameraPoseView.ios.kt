package com.namazcounter.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.interop.UIKitView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.PoseFrame
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.*
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIColor
import platform.UIKit.UIView

import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseIndex

private fun makeSimulatedPoseFrame(
    shoulder: Pair<Float, Float>,
    hip: Pair<Float, Float>,
    knee: Pair<Float, Float>,
    ankle: Pair<Float, Float>,
    nowMs: Long
): PoseFrame {
    val landmarks = MutableList(33) { Landmark(x = 0.5f, y = 0.5f, visibility = 0.9f) }
    landmarks[PoseIndex.NOSE] = Landmark(shoulder.first, shoulder.second - 0.12f, visibility = 0.9f)
    landmarks[PoseIndex.LEFT_SHOULDER] = Landmark(shoulder.first - 0.10f, shoulder.second, visibility = 0.9f)
    landmarks[PoseIndex.RIGHT_SHOULDER] = Landmark(shoulder.first + 0.10f, shoulder.second, visibility = 0.9f)
    landmarks[PoseIndex.LEFT_HIP] = Landmark(hip.first - 0.08f, hip.second, visibility = 0.9f)
    landmarks[PoseIndex.RIGHT_HIP] = Landmark(hip.first + 0.08f, hip.second, visibility = 0.9f)
    landmarks[PoseIndex.LEFT_KNEE] = Landmark(knee.first - 0.08f, knee.second, visibility = 0.9f)
    landmarks[PoseIndex.RIGHT_KNEE] = Landmark(knee.first + 0.08f, knee.second, visibility = 0.9f)
    landmarks[PoseIndex.LEFT_ANKLE] = Landmark(ankle.first - 0.08f, ankle.second, visibility = 0.9f)
    landmarks[PoseIndex.RIGHT_ANKLE] = Landmark(ankle.first + 0.08f, ankle.second, visibility = 0.9f)
    return PoseFrame(landmarks, nowMs)
}

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun CameraPoseView(
    modifier: Modifier,
    useFrontCamera: Boolean,
    onPose: (PoseFrame?) -> Unit,
) {
    val device = remember(useFrontCamera) {
        val position = if (useFrontCamera) AVCaptureDevicePositionFront else AVCaptureDevicePositionBack
        val devices = AVCaptureDevice.devices() as? List<*>
        devices?.filterIsInstance<AVCaptureDevice>()?.firstOrNull { it.position == position }
    }

    if (device == null) {
        // iOS Simulator has no hardware camera attached -> Provide interactive simulator test mode
        var isSimulating by remember { mutableStateOf(false) }
        var currentPhaseLabel by remember { mutableStateOf("") }

        LaunchedEffect(isSimulating) {
            if (!isSimulating) return@LaunchedEffect
            val sequence = listOf(
                "Standing Qiyam" to { makeSimulatedPoseFrame(0.50f to 0.25f, 0.50f to 0.48f, 0.50f to 0.68f, 0.50f to 0.88f, currentTimeMillis()) },
                "Bowing Ruku" to { makeSimulatedPoseFrame(0.28f to 0.50f, 0.50f to 0.50f, 0.50f to 0.68f, 0.50f to 0.88f, currentTimeMillis()) },
                "Standing Qiyam" to { makeSimulatedPoseFrame(0.50f to 0.25f, 0.50f to 0.48f, 0.50f to 0.68f, 0.50f to 0.88f, currentTimeMillis()) },
                "Prostrating Sajda 1" to { makeSimulatedPoseFrame(0.30f to 0.82f, 0.46f to 0.72f, 0.52f to 0.82f, 0.58f to 0.82f, currentTimeMillis()) },
                "Sitting Jalsa" to { makeSimulatedPoseFrame(0.50f to 0.62f, 0.50f to 0.76f, 0.50f to 0.84f, 0.52f to 0.85f, currentTimeMillis()) },
                "Prostrating Sajda 2" to { makeSimulatedPoseFrame(0.30f to 0.82f, 0.46f to 0.72f, 0.52f to 0.82f, 0.58f to 0.82f, currentTimeMillis()) },
                "Standing Qiyam" to { makeSimulatedPoseFrame(0.50f to 0.25f, 0.50f to 0.48f, 0.50f to 0.68f, 0.50f to 0.88f, currentTimeMillis()) }
            )

            // Run 2 full simulated rakats
            for (rakat in 1..2) {
                for ((label, frameGenerator) in sequence) {
                    currentPhaseLabel = "Rakat $rakat: $label"
                    // Hold each posture for 1.1s (11 frames at 100ms) to satisfy debounce
                    repeat(11) {
                        onPose(frameGenerator())
                        delay(100)
                    }
                }
            }
            currentPhaseLabel = "Prayer Completed!"
            delay(1500)
            isSimulating = false
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF070B14)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .padding(24.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF131F37).copy(alpha = 0.90f))
                    .border(1.dp, Color(0xFF00F0FF).copy(alpha = 0.40f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "📷 iOS Simulator Test Mode",
                        color = Color(0xFF00F0FF),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Apple iOS Simulator has no hardware camera. Run an automated AI prayer cycle or use the manual controls below.",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))

                    // Interactive Simulation Trigger Button
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSimulating) Color(0xFFDC2626) else Color(0xFF0284C7)
                            )
                            .clickable { isSimulating = !isSimulating }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (isSimulating) "⏹ Stop Simulation" else "▶️ Run Simulated Prayer (AI Demo)",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (isSimulating) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = currentPhaseLabel,
                            color = Color(0xFF38BDF8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    } else {
        // Physical iOS Device with real camera hardware
        val session = remember { AVCaptureSession() }
        val previewLayer = remember {
            AVCaptureVideoPreviewLayer(session = session).apply {
                videoGravity = AVLayerVideoGravityResizeAspectFill
            }
        }

        DisposableEffect(device) {
            try {
                session.beginConfiguration()
                session.sessionPreset = AVCaptureSessionPresetHigh
                val input = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null)
                if (input != null && session.canAddInput(input)) {
                    session.addInput(input)
                }
                session.commitConfiguration()
                session.startRunning()
            } catch (_: Throwable) {}

            onDispose {
                try {
                    session.stopRunning()
                } catch (_: Throwable) {}
            }
        }

        UIKitView(
            factory = {
                val container = UIView().apply {
                    backgroundColor = UIColor.blackColor
                    layer.addSublayer(previewLayer)
                }
                container
            },
            modifier = modifier.fillMaxSize(),
            update = { view ->
                previewLayer.frame = view.bounds
            }
        )
    }
}
