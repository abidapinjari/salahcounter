package com.namazcounter.platform

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.namazcounter.domain.ActivePhysicalLens
import com.namazcounter.domain.CameraLensMode
import com.namazcounter.domain.CloseRangeLensAutoSwitcher
import com.namazcounter.domain.DualCameraCapabilities
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PersonFittingDetector
import com.namazcounter.domain.PoseFrame
import com.namazcounter.ui.LocalAppStrings
import com.namazcounter.ui.LocalOnCameraInterrupted
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "CameraPoseView"
private const val MODEL_ASSET = "pose_landmarker_lite.task"
private const val ANALYSIS_INTERVAL_MS = 50L
private const val IN_FLIGHT_WATCHDOG_MS = 250L
private const val MAX_DETECTED_POSES = 3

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
    onPoses: ((List<PoseFrame>) -> Unit)?,
    lockedTargetFrame: PoseFrame?,
    onFrameAspectRatio: ((Float) -> Unit)?,
    lensMode: CameraLensMode,
    isDuoFormFactor: Boolean,
    onDualCameraCapabilitiesChanged: ((DualCameraCapabilities) -> Unit)?,
    onFrameRotation: ((Int) -> Unit)?,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val strings = LocalAppStrings.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var initError by remember { mutableStateOf<String?>(null) }
    var retryNonce by remember { mutableStateOf(0) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    val latestOnPose by rememberUpdatedState(onPose)
    val latestOnPoses by rememberUpdatedState(onPoses)
    val latestOnFrameAspectRatio by rememberUpdatedState(onFrameAspectRatio)
    val latestOnCapabilities by rememberUpdatedState(onDualCameraCapabilitiesChanged)
    val latestOnCameraInterrupted by rememberUpdatedState(LocalOnCameraInterrupted.current)
    val latestOnFrameRotation by rememberUpdatedState(onFrameRotation)
    val displayRotationDeg = when (view.display?.rotation ?: Surface.ROTATION_0) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }
    LaunchedEffect(displayRotationDeg) {
        latestOnFrameRotation?.invoke(displayRotationDeg)
    }

    // Thread-safe holders read by MediaPipe's background result/model threads (zero Compose snapshot reads off-main)
    val stringsRef = remember { AtomicReference(strings) }
    val lockedTargetFrameRef = remember { AtomicReference<PoseFrame?>(lockedTargetFrame) }
    val lensModeRef = remember { AtomicReference(lensMode) }
    val isDuoFormFactorRef = remember { AtomicReference(isDuoFormFactor) }
    val hasMultiPoseCallbackRef = remember { AtomicBoolean(onPoses != null) }
    val onCapabilitiesRef = remember { AtomicReference(onDualCameraCapabilitiesChanged) }
    SideEffect {
        stringsRef.set(strings)
        lockedTargetFrameRef.set(lockedTargetFrame)
        lensModeRef.set(lensMode)
        isDuoFormFactorRef.set(isDuoFormFactor)
        hasMultiPoseCallbackRef.set(onPoses != null)
        onCapabilitiesRef.set(onDualCameraCapabilitiesChanged)
    }

    val lensSwitcherLock = remember(useFrontCamera) { Any() }
    val lensAutoSwitcher = remember(useFrontCamera) { CloseRangeLensAutoSwitcher() }

    // Dynamically observe CameraX zoomState LiveData so ultra-wide capability updates as soon as hardware reports it
    var observedZoomState by remember(boundCamera) {
        mutableStateOf<ZoomState?>(boundCamera?.cameraInfo?.zoomState?.value)
    }
    DisposableEffect(boundCamera) {
        val cam = boundCamera ?: return@DisposableEffect onDispose { }
        val owner = context.findLifecycleOwner() ?: return@DisposableEffect onDispose { }
        val zoomObserver = Observer<ZoomState> { zs ->
            observedZoomState = zs
        }
        cam.cameraInfo.zoomState.observe(owner, zoomObserver)
        onDispose {
            try {
                cam.cameraInfo.zoomState.removeObserver(zoomObserver)
            } catch (_: Throwable) { }
        }
    }

    val observedMinZoom = observedZoomState?.minZoomRatio
    val observedMaxZoom = observedZoomState?.maxZoomRatio
    LaunchedEffect(boundCamera, observedMinZoom, observedMaxZoom, lensMode, isDuoFormFactor) {
        val cam = boundCamera
        val zoom = observedZoomState ?: cam?.cameraInfo?.zoomState?.value
        val minZoom = zoom?.minZoomRatio ?: 1.0f
        val maxZoom = (zoom?.maxZoomRatio ?: 1.0f).coerceAtLeast(minZoom)
        val supportsUltraWide = minZoom < 0.85f
        val decision = synchronized(lensSwitcherLock) {
            lensAutoSwitcher.evaluate(
                frame = null,
                nowMs = SystemClock.uptimeMillis(),
                lensMode = lensMode,
                supportsUltraWide = supportsUltraWide,
                isDuoFormFactor = isDuoFormFactor,
            )
        }
        if (cam != null && supportsUltraWide) {
            when (lensMode) {
                CameraLensMode.ULTRA_WIDE -> {
                    cam.cameraControl.setZoomRatio(maxOf(minZoom, 0.65f))
                }
                CameraLensMode.WIDE -> {
                    cam.cameraControl.setZoomRatio(1.0f.coerceIn(minZoom, maxZoom))
                }
                CameraLensMode.AUTO -> Unit
            }
        }
        latestOnCapabilities?.invoke(
            DualCameraCapabilities(
                supportsUltraWide = supportsUltraWide,
                isDuoFormFactor = isDuoFormFactor,
                activeLens = decision.targetLens,
                lensMode = lensMode,
                autoSwitchedCloseRange = decision.autoSwitchedCloseRange,
            )
        )
    }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(useFrontCamera, granted, retryNonce) {
        if (!granted) return@DisposableEffect onDispose { }
        initError = null
        val owner = context.findLifecycleOwner()
        if (owner == null) {
            initError = stringsRef.get().cameraInitErrorLifecycle
            return@DisposableEffect onDispose { }
        }

        val main = Handler(Looper.getMainLooper())
        val closed = AtomicBoolean(false)
        val modelLoadFailed = AtomicBoolean(false)
        val inferenceInFlight = AtomicBoolean(false)
        val lastDetectSubmittedMs = AtomicLong(0L)
        val landmarkerLock = Any()
        val poolLock = Any()
        val landmarkerRef = AtomicReference<PoseLandmarker?>(null)
        val analysisRef = AtomicReference<ImageAnalysis?>(null)
        val cameraRef = AtomicReference<Camera?>(null)
        val bitmapPool = arrayOfNulls<Bitmap>(2)
        val rotatedBitmapPool = arrayOfNulls<Bitmap>(2)
        val rotatedCanvasPool = arrayOfNulls<Canvas>(2)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val modelExecutor = Executors.newSingleThreadExecutor()
        var provider: ProcessCameraProvider? = null
        var cameraStateObserver: Observer<CameraState>? = null
        var hasOpenedCamera = false

        val layoutChangeListener = android.view.View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            if (closed.get()) return@OnLayoutChangeListener
            val displayRotation = view.display?.rotation ?: return@OnLayoutChangeListener
            val currentAnalysis = analysisRef.get()
            if (currentAnalysis != null && currentAnalysis.targetRotation != displayRotation) {
                currentAnalysis.targetRotation = displayRotation
            }
        }
        previewView.addOnLayoutChangeListener(layoutChangeListener)

        var notFittingConsecutiveFrames = 0
        var lastZoomAdjustmentTime = 0L

        fun fail(msg: String) {
            main.post {
                if (!closed.get()) {
                    initError = msg
                }
            }
        }

        val onResult: (List<PoseFrame>) -> Unit = { poses ->
            if (!closed.get()) {
                // Run close-range lens/zoom auto-switching ONLY on the locked worshipper
                val zoomFrame = if (hasMultiPoseCallbackRef.get()) {
                    lockedTargetFrameRef.get() ?: poses.singleOrNull()
                } else {
                    poses.firstOrNull()
                }
                val currentLensMode = lensModeRef.get()
                val currentIsDuo = isDuoFormFactorRef.get()
                val cam = cameraRef.get()
                val zoom = cam?.cameraInfo?.zoomState?.value

                if (cam != null && zoom != null && currentLensMode == CameraLensMode.AUTO) {
                    val currentZoom = zoom.zoomRatio
                    val minHardwareZoom = zoom.minZoomRatio
                    val maxHardwareZoom = zoom.maxZoomRatio.coerceAtLeast(minHardwareZoom)
                    val supportsUltraWide = minHardwareZoom < 0.85f
                    val now = SystemClock.uptimeMillis()

                    if (supportsUltraWide) {
                        // Bi-directional WIDE <-> ULTRA_WIDE switching with hysteresis & Duo close-range sensitivity
                        val decision = synchronized(lensSwitcherLock) {
                            lensAutoSwitcher.evaluate(
                                frame = zoomFrame,
                                nowMs = now,
                                lensMode = CameraLensMode.AUTO,
                                supportsUltraWide = true,
                                isDuoFormFactor = currentIsDuo,
                            )
                        }
                        if (decision.switched) {
                            val targetZoom = if (decision.targetLens == ActivePhysicalLens.ULTRA_WIDE) {
                                maxOf(minHardwareZoom, 0.65f)
                            } else {
                                1.0f.coerceIn(minHardwareZoom, maxHardwareZoom)
                            }
                            cam.cameraControl.setZoomRatio(targetZoom)
                            lastZoomAdjustmentTime = now
                            notFittingConsecutiveFrames = 0
                            main.post {
                                if (!closed.get()) {
                                    onCapabilitiesRef.get()?.invoke(
                                        DualCameraCapabilities(
                                            supportsUltraWide = true,
                                            isDuoFormFactor = currentIsDuo,
                                            activeLens = decision.targetLens,
                                            lensMode = currentLensMode,
                                            autoSwitchedCloseRange = decision.autoSwitchedCloseRange,
                                        )
                                    )
                                }
                            }
                        }
                    } else if (zoomFrame == null) {
                        notFittingConsecutiveFrames = 0
                    } else {
                        if (PersonFittingDetector.shouldZoomOut(zoomFrame)) {
                            notFittingConsecutiveFrames++
                        } else {
                            notFittingConsecutiveFrames = 0
                        }
                        if (notFittingConsecutiveFrames >= 3 && (now - lastZoomAdjustmentTime >= 1500L)) {
                            val targetZoom = PersonFittingDetector.calculateSafeZoomRatio(currentZoom, minHardwareZoom, zoomFrame)
                            if (targetZoom < currentZoom - 0.02f) {
                                cam.cameraControl.setZoomRatio(targetZoom)
                                lastZoomAdjustmentTime = now
                                notFittingConsecutiveFrames = 0
                            }
                        }
                    }
                } else {
                    notFittingConsecutiveFrames = 0
                }

                main.post {
                    if (!closed.get()) {
                        val multiCallback = latestOnPoses
                        if (multiCallback != null) {
                            multiCallback(poses)
                        } else {
                            latestOnPose(poses.firstOrNull())
                        }
                    }
                }
            }
        }

        // 1) Load the model on a background thread.
        modelExecutor.execute {
            try {
                val buffer = loadModel(context)
                if (buffer == null) {
                    modelLoadFailed.set(true)
                    fail(stringsRef.get().cameraInitErrorModelMissing)
                } else {
                    val lm = createLandmarker(
                        context = context,
                        model = buffer,
                        mirrorX = useFrontCamera,
                        inferenceInFlight = inferenceInFlight,
                        onResult = onResult,
                    )
                    synchronized(landmarkerLock) {
                        if (closed.get()) {
                            lm.close()
                        } else {
                            landmarkerRef.set(lm)
                        }
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.e(TAG, "model init failed", t)
                modelLoadFailed.set(true)
                fail(stringsRef.get().cameraInitErrorModelFailed.replace("%1", t.message ?: ""))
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
                val analysisResolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                        )
                    )
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(analysisResolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setOutputImageRotationEnabled(true)
                    .build()
                previewView.display?.rotation?.let { initialRotation ->
                    analysis.targetRotation = initialRotation
                }
                analysisRef.set(analysis)
                var lastAnalyzedMs = 0L
                var lastReportedAspect = 0f
                var poolSlot = 0
                val rotationMatrix = Matrix()
                analysis.setAnalyzer(analysisExecutor) { proxy ->
                    if (closed.get()) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    val now = SystemClock.uptimeMillis()
                    // Balanced ~20 fps pacing (50ms) + in-flight inference gate avoids Bitmap
                    // allocations and frame pileup whenever MediaPipe is still processing the last frame.
                    val inFlightTimedOut = (now - lastDetectSubmittedMs.get()) >= IN_FLIGHT_WATCHDOG_MS
                    if (now - lastAnalyzedMs < ANALYSIS_INTERVAL_MS ||
                        (inferenceInFlight.get() && !inFlightTimedOut)
                    ) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    lastAnalyzedMs = now
                    val slot = poolSlot
                    poolSlot = (poolSlot + 1) and 1
                    val aspect = analyse(
                        proxy = proxy,
                        landmarkerLock = landmarkerLock,
                        poolLock = poolLock,
                        closed = closed,
                        inferenceInFlight = inferenceInFlight,
                        lastDetectSubmittedMs = lastDetectSubmittedMs,
                        landmarkerRef = landmarkerRef,
                        bitmapPool = bitmapPool,
                        rotatedBitmapPool = rotatedBitmapPool,
                        rotatedCanvasPool = rotatedCanvasPool,
                        poolSlot = slot,
                        rotationMatrix = rotationMatrix,
                        timestampMs = now,
                    )
                    if (aspect > 0f && kotlin.math.abs(aspect - lastReportedAspect) > 0.01f) {
                        lastReportedAspect = aspect
                        main.post {
                            if (!closed.get()) {
                                latestOnFrameAspectRatio?.invoke(aspect)
                            }
                        }
                    }
                }
                val selector =
                    if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                p.unbindAll()
                val camera = p.bindToLifecycle(owner, selector, preview, analysis)
                cameraRef.set(camera)
                main.post {
                    if (!closed.get()) {
                        boundCamera = camera
                    }
                }
                val observer = Observer<CameraState> { camState ->
                    if (closed.get()) return@Observer
                    when {
                        camState.error != null -> {
                            latestOnCameraInterrupted(true)
                            fail(stringsRef.get().cameraInitErrorCode.replace("%1", camState.error?.code?.toString().orEmpty()))
                        }
                        camState.type == CameraState.Type.OPEN -> {
                            hasOpenedCamera = true
                            main.post {
                                if (!closed.get() && !modelLoadFailed.get()) {
                                    initError = null
                                }
                            }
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
                fail(stringsRef.get().cameraInitErrorOpen.replace("%1", t.message ?: ""))
                main.post { if (!closed.get()) latestOnCameraInterrupted(true) }
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            closed.set(true)
            previewView.removeOnLayoutChangeListener(layoutChangeListener)
            // Detach ImageAnalysis callback BEFORE unbinding and shutting down executors so no
            // new frame can enter analyse() during teardown.
            try { analysisRef.getAndSet(null)?.clearAnalyzer() } catch (_: Throwable) { }
            val prevCamera = cameraRef.getAndSet(null)
            boundCamera = null
            cameraStateObserver?.let { obs ->
                try { prevCamera?.cameraInfo?.cameraState?.removeObserver(obs) } catch (_: Throwable) { }
            }
            cameraStateObserver = null
            try { provider?.unbindAll() } catch (_: Throwable) { }

            // Close MediaPipe PoseLandmarker BEFORE recycling bitmap pools so its internal
            // LIVE_STREAM thread finishes reading any submitted MPImage before bmp.recycle().
            modelExecutor.shutdown()
            synchronized(landmarkerLock) {
                try { landmarkerRef.getAndSet(null)?.close() } catch (_: Throwable) { }
            }

            val recyclePoolsTask = Runnable {
                synchronized(poolLock) {
                    for (i in bitmapPool.indices) {
                        val bmp = bitmapPool[i]
                        bitmapPool[i] = null
                        if (bmp != null && !bmp.isRecycled) {
                            bmp.recycle()
                        }
                    }
                    for (i in rotatedBitmapPool.indices) {
                        rotatedCanvasPool[i] = null
                        val bmp = rotatedBitmapPool[i]
                        rotatedBitmapPool[i] = null
                        if (bmp != null && !bmp.isRecycled) {
                            bmp.recycle()
                        }
                    }
                }
            }
            // Enqueue bitmap pool recycling on the single-threaded analysisExecutor so it runs
            // strictly after any in-flight analyse() call finishes (preventing use-after-recycle).
            val scheduledRecycle = try {
                analysisExecutor.execute(recyclePoolsTask)
                true
            } catch (_: Throwable) {
                false
            }
            analysisExecutor.shutdown()
            val terminated = try {
                analysisExecutor.awaitTermination(300, TimeUnit.MILLISECONDS)
            } catch (_: Throwable) {
                false
            }
            if (!scheduledRecycle && terminated) {
                recyclePoolsTask.run()
            }
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        if (!granted) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xDD0A1520))
                    .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = strings.slide4Desc,
                    color = Color.White,
                    fontSize = 13.5.sp,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = { launcher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.testTag("camera_allow_button"),
                ) {
                    Text(strings.allowCamera)
                }
            }
        } else {
            val errorMessage = initError
            if (errorMessage != null) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .testTag("camera_init_error_card")
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xEE1A1215))
                    .border(1.2.dp, Color(0xFFFB7185).copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = strings.cameraErrorTitle,
                    color = Color(0xFFFB7185),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = errorMessage,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                )
                Button(
                    onClick = { retryNonce += 1 },
                    modifier = Modifier.testTag("camera_retry_button"),
                ) {
                    Text(strings.cameraErrorRetry)
                }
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

private fun createLandmarker(
    context: Context,
    model: ByteBuffer,
    mirrorX: Boolean,
    inferenceInFlight: AtomicBoolean,
    onResult: (List<PoseFrame>) -> Unit,
): PoseLandmarker {
    val minConf = com.namazcounter.domain.fusion.FusionConfig.DEFAULT.cameraMinConfidence
    val options = PoseLandmarker.PoseLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(model).build())
        .setRunningMode(RunningMode.LIVE_STREAM)
        .setNumPoses(MAX_DETECTED_POSES)
        .setMinPoseDetectionConfidence(minConf)
        .setMinPosePresenceConfidence(minConf)
        .setMinTrackingConfidence(minConf)
        .setResultListener { result, _ ->
            inferenceInFlight.set(false)
            val landmarksList = result.landmarks()
            val worldList = result.worldLandmarks()
            if (landmarksList.isEmpty()) {
                onResult(emptyList())
            } else {
                val nowMs = System.currentTimeMillis()
                val frames = landmarksList.mapIndexed { idx, pose ->
                    val rawWorld = worldList.getOrNull(idx)
                    val mappedWorld = if (rawWorld != null && rawWorld.isNotEmpty()) {
                        rawWorld.map { wl ->
                            val wx = wl.x()
                            Landmark(
                                x = if (mirrorX) -wx else wx,
                                y = wl.y(),
                                z = wl.z(),
                                visibility = wl.visibility().orElse(0f),
                            )
                        }
                    } else {
                        null
                    }
                    PoseFrame(
                        landmarks = pose.map {
                            val rawX = it.x().coerceIn(0f, 1f)
                            Landmark(
                                x = if (mirrorX) (1f - rawX) else rawX,
                                y = it.y().coerceIn(0f, 1f),
                                z = it.z(),
                                visibility = it.visibility().orElse(0f),
                            )
                        },
                        timestampMs = nowMs,
                        worldLandmarks = mappedWorld,
                    )
                }
                onResult(frames)
            }
        }
        .setErrorListener { e ->
            inferenceInFlight.set(false)
            android.util.Log.e(TAG, "MediaPipe error: ${e.message}")
        }
        .build()
    return PoseLandmarker.createFromOptions(context, options)
}

private fun acquireFrameBitmap(
    proxy: ImageProxy,
    bitmapPool: Array<Bitmap?>,
    poolSlot: Int,
): Bitmap {
    val plane = proxy.planes.firstOrNull()
    val w = proxy.width
    val h = proxy.height
    // Fast zero-allocation path for tightly-packed CameraX RGBA_8888 buffers (common 640x480 case).
    if (plane != null && plane.pixelStride == 4 && plane.rowStride == w * 4 && w > 0 && h > 0) {
        val existing = bitmapPool[poolSlot]
        val reusable = if (existing != null && !existing.isRecycled && existing.width == w && existing.height == h) {
            existing
        } else {
            existing?.takeIf { !it.isRecycled }?.recycle()
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmapPool[poolSlot] = it }
        }
        val buf = plane.buffer
        buf.rewind()
        reusable.copyPixelsFromBuffer(buf)
        return reusable
    }
    return proxy.toBitmap()
}

private fun analyse(
    proxy: ImageProxy,
    landmarkerLock: Any,
    poolLock: Any,
    closed: AtomicBoolean,
    inferenceInFlight: AtomicBoolean,
    lastDetectSubmittedMs: AtomicLong,
    landmarkerRef: AtomicReference<PoseLandmarker?>,
    bitmapPool: Array<Bitmap?>,
    rotatedBitmapPool: Array<Bitmap?>,
    rotatedCanvasPool: Array<Canvas?>,
    poolSlot: Int,
    rotationMatrix: Matrix,
    timestampMs: Long,
): Float {
    try {
        if (closed.get() || landmarkerRef.get() == null) return 0f
        synchronized(poolLock) {
            if (closed.get() || landmarkerRef.get() == null) return 0f
            val raw = acquireFrameBitmap(proxy, bitmapPool, poolSlot)
            val rotation = ((proxy.imageInfo.rotationDegrees % 360) + 360) % 360
            val bmp = if (rotation == 0) {
                raw
            } else {
                val swapDims = rotation == 90 || rotation == 270
                val dstW = if (swapDims) raw.height else raw.width
                val dstH = if (swapDims) raw.width else raw.height
                val existingRot = rotatedBitmapPool[poolSlot]
                val reusableRot = if (
                    existingRot != null &&
                    !existingRot.isRecycled &&
                    existingRot.width == dstW &&
                    existingRot.height == dstH
                ) {
                    existingRot
                } else {
                    existingRot?.takeIf { !it.isRecycled }?.recycle()
                    val allocated = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
                    rotatedBitmapPool[poolSlot] = allocated
                    rotatedCanvasPool[poolSlot] = Canvas(allocated)
                    allocated
                }
                val canvas = rotatedCanvasPool[poolSlot] ?: Canvas(reusableRot).also {
                    rotatedCanvasPool[poolSlot] = it
                }
                rotationMatrix.reset()
                rotationMatrix.postTranslate(-raw.width * 0.5f, -raw.height * 0.5f)
                rotationMatrix.postRotate(rotation.toFloat())
                rotationMatrix.postTranslate(dstW * 0.5f, dstH * 0.5f)
                canvas.drawBitmap(raw, rotationMatrix, null)
                if (raw !== bitmapPool[poolSlot] && !raw.isRecycled) {
                    raw.recycle()
                }
                reusableRot
            }
            if (closed.get() || bmp.isRecycled) return 0f
            val aspect = if (bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 0f
            val mpImage = BitmapImageBuilder(bmp).build()
            synchronized(landmarkerLock) {
                if (closed.get()) return aspect
                val landmarker = landmarkerRef.get() ?: return aspect
                inferenceInFlight.set(true)
                lastDetectSubmittedMs.set(timestampMs)
                landmarker.detectAsync(mpImage, timestampMs)
            }
            return aspect
        }
    } catch (t: Throwable) {
        inferenceInFlight.set(false)
        android.util.Log.w(TAG, "frame skipped: ${t.message}")
        return 0f
    } finally {
        proxy.close()
    }
}
