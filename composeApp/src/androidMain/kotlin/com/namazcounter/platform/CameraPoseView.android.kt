package com.namazcounter.platform

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PersonFittingDetector
import com.namazcounter.domain.PoseFrame
import com.namazcounter.ui.LocalOnCameraInterrupted
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "CameraPoseView"
private const val MODEL_ASSET = "pose_landmarker_lite.task"

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}

@Composable
actual fun CameraPoseView(
    modifier: Modifier,
    useFrontCamera: Boolean,
    onPose: (PoseFrame?) -> Unit,
) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var status by remember { mutableStateOf("Starting camera…") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    val latestOnPose by rememberUpdatedState(onPose)
    val latestOnCameraInterrupted by rememberUpdatedState(LocalOnCameraInterrupted.current)
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(useFrontCamera, granted) {
        if (!granted) return@DisposableEffect onDispose { }
        val owner = context.findLifecycleOwner()
        if (owner == null) {
            status = "Error: cannot find activity lifecycle"
            return@DisposableEffect onDispose { }
        }

        val main = Handler(Looper.getMainLooper())
        val closed = AtomicBoolean(false)
        val landmarkerRef = AtomicReference<PoseLandmarker?>(null)
        val cameraRef = AtomicReference<Camera?>(null)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val modelExecutor = Executors.newSingleThreadExecutor()
        var provider: ProcessCameraProvider? = null
        var cameraStateObserver: Observer<CameraState>? = null
        var hasOpenedCamera = false

        var notFittingConsecutiveFrames = 0
        var lastZoomAdjustmentTime = 0L

        fun show(s: String) {
            main.post { if (!closed.get() && s != status) status = s }
        }

        var frameCounter = 0L
        val onResult: (PoseFrame?) -> Unit = { frame ->
            if (frame == null) {
                notFittingConsecutiveFrames = 0
                show("No person detected. Step back so your whole body is visible.")
                main.post { if (!closed.get()) latestOnPose(null) }
            } else {
                val needsZoom = PersonFittingDetector.shouldZoomOut(frame)
                if (needsZoom) {
                    notFittingConsecutiveFrames++
                } else {
                    notFittingConsecutiveFrames = 0
                }

                val now = SystemClock.uptimeMillis()
                // Require 3 consecutive frames of clipping and a 1.5s cooldown between zoom adjustments.
                if (notFittingConsecutiveFrames >= 3 && (now - lastZoomAdjustmentTime >= 1500L)) {
                    val cam = cameraRef.get()
                    val zoom = cam?.cameraInfo?.zoomState?.value
                    if (zoom != null) {
                        val currentZoom = zoom.zoomRatio
                        val minHardwareZoom = zoom.minZoomRatio
                        // Calculate safe, bounded zoom ratio (maintains ~1.5m envelope around worshipper,
                        // avoiding over-zooming out into wide room space where other people could enter).
                        val targetZoom = PersonFittingDetector.calculateSafeZoomRatio(currentZoom, minHardwareZoom, frame)
                        if (targetZoom < currentZoom - 0.02f) {
                            cam.cameraControl.setZoomRatio(targetZoom)
                            lastZoomAdjustmentTime = now
                            notFittingConsecutiveFrames = 0
                            show("Refining 1.5m focus around worshipper…")
                        } else {
                            show("Optimal 1.5m prayer area framed ✓")
                        }
                    }
                } else if (PersonFittingDetector.hasExcessiveGap(frame)) {
                    show("Framed on mussalla (1.5m focus) ✓")
                } else if (!needsZoom) {
                    show("Person framed ✓")
                }

                main.post { if (!closed.get()) latestOnPose(frame) }
            }
        }

        // 1) Load the model on a background thread.
        modelExecutor.execute {
            try {
                show("Loading pose model…")
                val buffer = loadModel(context)
                if (buffer == null) {
                    show("Pose model not found. Install from Google Play, or use a build made with -PbundleModel=true.")
                } else {
                    val lm = createLandmarker(context, buffer, onResult)
                    if (closed.get()) {
                        lm.close()
                    } else {
                        landmarkerRef.set(lm)
                        show("Looking for a person…")
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.e(TAG, "model init failed", t)
                show("Pose model error: ${t.message}")
            }
        }

        // 2) Start the camera right away (preview works even while the model loads).
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                if (closed.get()) return@addListener
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                var lastAnalyzedMs = 0L
                analysis.setAnalyzer(analysisExecutor) { proxy ->
                    val now = SystemClock.uptimeMillis()
                    // Throttle analysis to ~13-14 fps (every 75ms) to preserve battery, reduce thermals,
                    // and minimize GC thrashing during long prayer sessions while easily satisfying the 600ms debounce.
                    if (now - lastAnalyzedMs < 75L) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    lastAnalyzedMs = now
                    analyse(proxy, landmarkerRef.get(), now)
                }
                val selector =
                    if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                p.unbindAll()
                val camera = p.bindToLifecycle(owner, selector, preview, analysis)
                cameraRef.set(camera)
                val observer = Observer<CameraState> { camState ->
                    if (closed.get()) return@Observer
                    when {
                        camState.error != null -> {
                            latestOnCameraInterrupted(true)
                        }
                        camState.type == CameraState.Type.OPEN -> {
                            hasOpenedCamera = true
                            latestOnCameraInterrupted(false)
                        }
                        hasOpenedCamera && (
                            camState.type == CameraState.Type.CLOSED ||
                                camState.type == CameraState.Type.CLOSING ||
                                camState.type == CameraState.Type.PENDING_OPEN
                            ) -> {
                            latestOnCameraInterrupted(true)
                        }
                    }
                }
                cameraStateObserver = observer
                camera.cameraInfo.cameraState.observe(owner, observer)
            } catch (t: Throwable) {
                android.util.Log.e(TAG, "camera start failed", t)
                show("Camera error: ${t.message}")
                main.post { if (!closed.get()) latestOnCameraInterrupted(true) }
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            closed.set(true)
            val prevCamera = cameraRef.getAndSet(null)
            cameraStateObserver?.let { obs ->
                try { prevCamera?.cameraInfo?.cameraState?.removeObserver(obs) } catch (_: Throwable) { }
            }
            cameraStateObserver = null
            try { provider?.unbindAll() } catch (_: Throwable) { }
            analysisExecutor.shutdown()
            try { analysisExecutor.awaitTermination(300, TimeUnit.MILLISECONDS) } catch (_: Throwable) { }
            modelExecutor.shutdown()
            try { landmarkerRef.getAndSet(null)?.close() } catch (_: Throwable) { }
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        if (!granted) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).background(Color(0xCC000000)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Camera permission is needed. It is used only on your phone to see your posture. Nothing is recorded or sent.",
                    color = Color.White,
                )
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(top = 12.dp)) {
                    Text("Allow camera")
                }
            }
        }
    }
}

private fun directBuffer(bytes: ByteArray): ByteBuffer {
    val b = ByteBuffer.allocateDirect(bytes.size)
    b.put(bytes)
    b.rewind()
    return b
}

private fun loadModel(context: Context): ByteBuffer? {
    try {
        context.assets.open(MODEL_ASSET).use { return directBuffer(it.readBytes()) }
    } catch (_: IOException) {
        return null
    }
}

private fun createLandmarker(context: Context, model: ByteBuffer, onResult: (PoseFrame?) -> Unit): PoseLandmarker {
    val options = PoseLandmarker.PoseLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(model).build())
        .setRunningMode(RunningMode.LIVE_STREAM)
        .setNumPoses(1)
        .setMinPoseDetectionConfidence(0.55f)
        .setMinPosePresenceConfidence(0.55f)
        .setMinTrackingConfidence(0.55f)
        .setResultListener { result, _ ->
            val landmarksList = result.landmarks()
            val pose = landmarksList.firstOrNull()
            if (pose == null) {
                onResult(null)
            } else {
                onResult(
                    PoseFrame(
                        landmarks = pose.map { Landmark(it.x(), it.y(), it.z(), it.visibility().orElse(0f)) },
                        timestampMs = System.currentTimeMillis(),
                    )
                )
            }
        }
        .setErrorListener { e -> android.util.Log.e(TAG, "MediaPipe error: ${e.message}") }
        .build()
    return PoseLandmarker.createFromOptions(context, options)
}

private fun analyse(proxy: ImageProxy, landmarker: PoseLandmarker?, timestampMs: Long) {
    try {
        if (landmarker == null) return
        val raw = proxy.toBitmap()
        val rotation = proxy.imageInfo.rotationDegrees
        val bmp = if (rotation == 0) {
            raw
        } else {
            val m = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            raw.recycle()
            rotated
        }
        landmarker.detectAsync(BitmapImageBuilder(bmp).build(), timestampMs)
    } catch (t: Throwable) {
        android.util.Log.w(TAG, "frame skipped: ${t.message}")
    } finally {
        proxy.close()
    }
}
