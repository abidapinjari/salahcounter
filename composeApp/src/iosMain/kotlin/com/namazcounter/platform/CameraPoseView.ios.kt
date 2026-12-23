package com.namazcounter.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.UIKitView
import com.namazcounter.domain.ActivePhysicalLens
import com.namazcounter.domain.CameraLensMode
import com.namazcounter.domain.CloseRangeLensAutoSwitcher
import com.namazcounter.domain.DualCameraCapabilities
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.ui.LocalAppStrings
import com.namazcounter.ui.LocalOnCameraInterrupted
import com.namazcounter.ui.openIosAppSettings
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import kotlinx.coroutines.delay
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceDiscoverySession
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDevicePositionFront
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInDualWideCamera
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInTripleCamera
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInUltraWideCamera
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVCaptureInput
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionInterruptionEndedNotification
import platform.AVFoundation.AVCaptureSessionPreset1280x720
import platform.AVFoundation.AVCaptureSessionPreset640x480
import platform.AVFoundation.AVCaptureSessionPresetInputPriority
import platform.AVFoundation.AVCaptureSessionPresetMedium
import platform.AVFoundation.AVCaptureSessionWasInterruptedNotification
import platform.AVFoundation.AVCaptureVideoDataOutput
import platform.AVFoundation.AVCaptureVideoDataOutputSampleBufferDelegateProtocol
import platform.AVFoundation.AVCaptureVideoOrientationLandscapeLeft
import platform.AVFoundation.AVCaptureVideoOrientationLandscapeRight
import platform.AVFoundation.AVCaptureVideoOrientationPortrait
import platform.AVFoundation.AVCaptureVideoOrientationPortraitUpsideDown
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.deviceType
import platform.AVFoundation.maxAvailableVideoZoomFactor
import platform.AVFoundation.minAvailableVideoZoomFactor
import platform.AVFoundation.position
import platform.AVFoundation.requestAccessForMediaType
import platform.AVFoundation.videoZoomFactor
import platform.AVFoundation.virtualDeviceSwitchOverVideoZoomFactors
import platform.CoreGraphics.CGRectZero
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.ImageIO.CGImagePropertyOrientation
import platform.ImageIO.kCGImagePropertyOrientationDown
import platform.ImageIO.kCGImagePropertyOrientationDownMirrored
import platform.ImageIO.kCGImagePropertyOrientationLeft
import platform.ImageIO.kCGImagePropertyOrientationLeftMirrored
import platform.ImageIO.kCGImagePropertyOrientationRight
import platform.ImageIO.kCGImagePropertyOrientationRightMirrored
import platform.ImageIO.kCGImagePropertyOrientationUp
import platform.ImageIO.kCGImagePropertyOrientationUpMirrored
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIColor
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceOrientation
import platform.UIKit.UIDeviceOrientationDidChangeNotification
import platform.UIKit.UIInterfaceOrientation
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortrait
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIView
import platform.UIKit.UIWindowScene
import platform.Vision.VNDetectHumanBodyPoseRequest
import platform.Vision.VNHumanBodyPoseObservation
import platform.Vision.VNHumanBodyPoseObservationJointNameLeftAnkle
import platform.Vision.VNHumanBodyPoseObservationJointNameLeftEar
import platform.Vision.VNHumanBodyPoseObservationJointNameLeftElbow
import platform.Vision.VNHumanBodyPoseObservationJointNameLeftEye
import platform.Vision.VNHumanBodyPoseObservationJointNameLeftHip
import platform.Vision.VNHumanBodyPoseObservationJointNameLeftKnee
import platform.Vision.VNHumanBodyPoseObservationJointNameLeftShoulder
import platform.Vision.VNHumanBodyPoseObservationJointNameLeftWrist
import platform.Vision.VNHumanBodyPoseObservationJointNameNose
import platform.Vision.VNHumanBodyPoseObservationJointNameRightAnkle
import platform.Vision.VNHumanBodyPoseObservationJointNameRightEar
import platform.Vision.VNHumanBodyPoseObservationJointNameRightElbow
import platform.Vision.VNHumanBodyPoseObservationJointNameRightEye
import platform.Vision.VNHumanBodyPoseObservationJointNameRightHip
import platform.Vision.VNHumanBodyPoseObservationJointNameRightKnee
import platform.Vision.VNHumanBodyPoseObservationJointNameRightShoulder
import platform.Vision.VNHumanBodyPoseObservationJointNameRightWrist
import platform.Vision.VNHumanBodyPoseObservationJointsGroupNameAll
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNRecognizedPoint
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create

private const val VISION_MIN_FRAME_INTERVAL_MS = 45L // ~22 fps reactive pacing matching Android

// Extra MediaPipe 33-point indices mapped from Apple Vision's 17 body landmarks
private const val MP_LEFT_EYE = 2
private const val MP_RIGHT_EYE = 5
private const val MP_LEFT_EAR = 7
private const val MP_RIGHT_EAR = 8
private const val MP_LEFT_ELBOW = 13
private const val MP_RIGHT_ELBOW = 14
private const val MP_LEFT_WRIST = 15
private const val MP_RIGHT_WRIST = 16

private fun makeSimulatedPoseFrame(
    shoulder: Pair<Float, Float>,
    hip: Pair<Float, Float>,
    knee: Pair<Float, Float>,
    ankle: Pair<Float, Float>,
    nowMs: Long,
): PoseFrame {
    val landmarks = MutableList(PoseIndex.COUNT) { Landmark(x = 0.5f, y = 0.5f, visibility = 0.9f) }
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

/**
 * Custom UIView hosting [AVCaptureVideoPreviewLayer] that resizes the preview layer
 * cleanly inside [layoutSubviews] without Core Animation lag during orientation/bounds changes.
 */
@OptIn(ExperimentalForeignApi::class)
private class CameraPreviewContainerView(
    private val previewLayer: AVCaptureVideoPreviewLayer,
    private val onLayoutOrientationChanged: (UIInterfaceOrientation) -> Unit,
) : UIView(frame = CGRectZero.readValue()) {
    init {
        backgroundColor = UIColor.blackColor
        layer.addSublayer(previewLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val currentOrientation = readActiveInterfaceOrientationOnMain()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer.frame = bounds
        syncPreviewLayerVideoOrientation(previewLayer, currentOrientation)
        CATransaction.commit()
        onLayoutOrientationChanged(currentOrientation)
    }
}

private fun syncPreviewLayerVideoOrientation(
    previewLayer: AVCaptureVideoPreviewLayer,
    interfaceOrientation: UIInterfaceOrientation,
) {
    val connection = previewLayer.connection ?: return
    if (!connection.isVideoOrientationSupported()) return
    connection.videoOrientation = when (interfaceOrientation) {
        UIInterfaceOrientationPortraitUpsideDown -> AVCaptureVideoOrientationPortraitUpsideDown
        UIInterfaceOrientationLandscapeLeft -> AVCaptureVideoOrientationLandscapeLeft
        UIInterfaceOrientationLandscapeRight -> AVCaptureVideoOrientationLandscapeRight
        else -> AVCaptureVideoOrientationPortrait
    }
}

private class OrientationBox(var value: UIInterfaceOrientation)

private class DisposedFlag(private val lock: PlatformLock = PlatformLock()) {
    private var disposed: Boolean = false

    fun markDisposed() {
        lock.withLock { disposed = true }
    }

    fun isDisposed(): Boolean = lock.withLock { disposed }
}

private fun readActiveInterfaceOrientationOnMain(): UIInterfaceOrientation {
    val scenes = UIApplication.sharedApplication.connectedScenes
    var fallback: UIWindowScene? = null
    for (scene in scenes) {
        val ws = scene as? UIWindowScene ?: continue
        if (ws.activationState == UISceneActivationStateForegroundActive) {
            return ws.interfaceOrientation
        }
        if (fallback == null) fallback = ws
    }
    return fallback?.interfaceOrientation ?: UIInterfaceOrientationPortrait
}

private fun resolveVisionOrientation(
    isFrontCamera: Boolean,
    deviceOrientation: UIDeviceOrientation,
    fallbackInterfaceOrientation: UIInterfaceOrientation,
): CGImagePropertyOrientation {
    return when (deviceOrientation) {
        UIDeviceOrientation.UIDeviceOrientationPortrait ->
            if (isFrontCamera) kCGImagePropertyOrientationLeftMirrored else kCGImagePropertyOrientationRight
        UIDeviceOrientation.UIDeviceOrientationPortraitUpsideDown ->
            if (isFrontCamera) kCGImagePropertyOrientationRightMirrored else kCGImagePropertyOrientationLeft
        UIDeviceOrientation.UIDeviceOrientationLandscapeLeft ->
            if (isFrontCamera) kCGImagePropertyOrientationDownMirrored else kCGImagePropertyOrientationUp
        UIDeviceOrientation.UIDeviceOrientationLandscapeRight ->
            if (isFrontCamera) kCGImagePropertyOrientationUpMirrored else kCGImagePropertyOrientationDown
        else -> when (fallbackInterfaceOrientation) {
            UIInterfaceOrientationPortraitUpsideDown ->
                if (isFrontCamera) kCGImagePropertyOrientationRightMirrored else kCGImagePropertyOrientationLeft
            UIInterfaceOrientationLandscapeRight ->
                // Interface landscape-right corresponds to device landscape-left (top on left, charge on right)
                if (isFrontCamera) kCGImagePropertyOrientationDownMirrored else kCGImagePropertyOrientationUp
            UIInterfaceOrientationLandscapeLeft ->
                // Interface landscape-left corresponds to device landscape-right (top on right, charge on left)
                if (isFrontCamera) kCGImagePropertyOrientationUpMirrored else kCGImagePropertyOrientationDown
            else ->
                if (isFrontCamera) kCGImagePropertyOrientationLeftMirrored else kCGImagePropertyOrientationRight
        }
    }
}

/**
 * Dedicated on-device Apple Vision (`VNDetectHumanBodyPoseRequest`) delegate receiving video
 * buffers on a serial GCD queue and mapping anatomical joints into the shared 33-point [PoseFrame]
 * format (100% on-device Neural Engine, zero external SDKs, zero network).
 */
@OptIn(ExperimentalForeignApi::class)
private class VisionPoseSampleDelegate(
    private val isFrontCamera: () -> Boolean,
    private val isDisposed: () -> Boolean,
    private val fallbackInterfaceOrientation: () -> UIInterfaceOrientation,
    private val onPosesMain: (List<PoseFrame>) -> Unit,
    private val onAspectRatioMain: (Float) -> Unit,
) : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {

    private var lastProcessedMs: Long = 0L
    private var lastReportedAspect: Float = 0f
    private val poseRequest = VNDetectHumanBodyPoseRequest()

    fun resetReportedAspect() {
        lastReportedAspect = 0f
    }

    private val jointIndexMap: List<Pair<Any?, Int>> = listOf(
        VNHumanBodyPoseObservationJointNameNose to PoseIndex.NOSE,
        VNHumanBodyPoseObservationJointNameLeftEye to MP_LEFT_EYE,
        VNHumanBodyPoseObservationJointNameRightEye to MP_RIGHT_EYE,
        VNHumanBodyPoseObservationJointNameLeftEar to MP_LEFT_EAR,
        VNHumanBodyPoseObservationJointNameRightEar to MP_RIGHT_EAR,
        VNHumanBodyPoseObservationJointNameLeftShoulder to PoseIndex.LEFT_SHOULDER,
        VNHumanBodyPoseObservationJointNameRightShoulder to PoseIndex.RIGHT_SHOULDER,
        VNHumanBodyPoseObservationJointNameLeftElbow to MP_LEFT_ELBOW,
        VNHumanBodyPoseObservationJointNameRightElbow to MP_RIGHT_ELBOW,
        VNHumanBodyPoseObservationJointNameLeftWrist to MP_LEFT_WRIST,
        VNHumanBodyPoseObservationJointNameRightWrist to MP_RIGHT_WRIST,
        VNHumanBodyPoseObservationJointNameLeftHip to PoseIndex.LEFT_HIP,
        VNHumanBodyPoseObservationJointNameRightHip to PoseIndex.RIGHT_HIP,
        VNHumanBodyPoseObservationJointNameLeftKnee to PoseIndex.LEFT_KNEE,
        VNHumanBodyPoseObservationJointNameRightKnee to PoseIndex.RIGHT_KNEE,
        VNHumanBodyPoseObservationJointNameLeftAnkle to PoseIndex.LEFT_ANKLE,
        VNHumanBodyPoseObservationJointNameRightAnkle to PoseIndex.RIGHT_ANKLE,
    )

    override fun captureOutput(
        output: AVCaptureOutput,
        didOutputSampleBuffer: CMSampleBufferRef?,
        fromConnection: AVCaptureConnection,
    ) {
        if (isDisposed()) return
        val nowMs = currentTimeMillis()
        if (nowMs - lastProcessedMs < VISION_MIN_FRAME_INTERVAL_MS) return
        val buffer = didOutputSampleBuffer ?: return
        val pixelBuffer = CMSampleBufferGetImageBuffer(buffer) ?: return
        lastProcessedMs = nowMs

        val orientation = resolveVisionOrientation(
            isFrontCamera = isFrontCamera(),
            deviceOrientation = UIDevice.currentDevice.orientation,
            fallbackInterfaceOrientation = fallbackInterfaceOrientation(),
        )

        val bufW = CVPixelBufferGetWidth(pixelBuffer).toFloat()
        val bufH = CVPixelBufferGetHeight(pixelBuffer).toFloat()
        if (bufW > 0f && bufH > 0f) {
            val swapsAxes = orientation == kCGImagePropertyOrientationLeft ||
                orientation == kCGImagePropertyOrientationLeftMirrored ||
                orientation == kCGImagePropertyOrientationRight ||
                orientation == kCGImagePropertyOrientationRightMirrored
            val uprightAspect = if (swapsAxes) bufH / bufW else bufW / bufH
            if (kotlin.math.abs(uprightAspect - lastReportedAspect) > 0.01f) {
                lastReportedAspect = uprightAspect
                dispatch_async(dispatch_get_main_queue()) {
                    if (!isDisposed()) {
                        onAspectRatioMain(uprightAspect)
                    }
                }
            }
        }

        if (isDisposed()) return
        val frames: List<PoseFrame> = try {
            val handler = VNImageRequestHandler(
                cVPixelBuffer = pixelBuffer,
                orientation = orientation,
                options = emptyMap<Any?, Any>(),
            )
            val performed = handler.performRequests(listOf(poseRequest), error = null)
            if (!performed) {
                emptyList()
            } else {
                val observations = poseRequest.results
                    ?.filterIsInstance<VNHumanBodyPoseObservation>()
                    ?.take(4)
                    .orEmpty()
                observations.mapNotNull { obs -> mapObservationToPoseFrame(obs, nowMs) }
            }
        } catch (_: Throwable) {
            emptyList()
        }

        if (isDisposed()) return
        dispatch_async(dispatch_get_main_queue()) {
            if (!isDisposed()) {
                onPosesMain(frames)
            }
        }
    }

    private fun mapObservationToPoseFrame(
        observation: VNHumanBodyPoseObservation,
        nowMs: Long,
    ): PoseFrame? {
        val points = observation.recognizedPointsForGroupKey(
            VNHumanBodyPoseObservationJointsGroupNameAll,
            error = null,
        ) ?: return null

        val landmarks = MutableList(PoseIndex.COUNT) { Landmark(x = 0f, y = 0f, z = 0f, visibility = 0f) }
        var confidentCount = 0
        var bodyConfidentCount = 0

        for ((jointKey, mpIndex) in jointIndexMap) {
            if (jointKey == null) continue
            val recognized = points[jointKey] as? VNRecognizedPoint ?: continue
            val confidence = recognized.confidence
            if (confidence <= 0.05f) continue
            val (nx, ny) = recognized.location.useContents {
                // Vision normalized origin is bottom-left; PoseFrame/PostureClassifier expects top-left.
                x.toFloat().coerceIn(0f, 1f) to (1.0f - y.toFloat()).coerceIn(0f, 1f)
            }
            landmarks[mpIndex] = Landmark(x = nx, y = ny, z = 0f, visibility = confidence)
            if (confidence >= 0.36f) {
                confidentCount += 1
                if (mpIndex >= PoseIndex.LEFT_SHOULDER) {
                    bodyConfidentCount += 1
                }
            }
        }

        // Empty-room & face-only protection: pass face-free structural body rigs (>= 4 body joints)
        // or full multi-joint frames with at least 2 body joints; reject face-only busts/noise.
        if (bodyConfidentCount < 4 && (confidentCount < 6 || bodyConfidentCount < 2)) return null
        return PoseFrame(landmarks = landmarks, timestampMs = nowMs)
    }
}

private data class IosDualCameraRig(
    val virtualMultiCam: AVCaptureDevice?,
    val wideSwitchOverZoom: Double,
    val wideDevice: AVCaptureDevice?,
    val ultraWideDevice: AVCaptureDevice?,
    val actualIsFront: Boolean,
) {
    val primaryDevice: AVCaptureDevice?
        get() = virtualMultiCam ?: wideDevice ?: ultraWideDevice

    val supportsUltraWide: Boolean
        get() = (virtualMultiCam != null && wideSwitchOverZoom > 1.05) ||
            (ultraWideDevice != null && wideDevice != null)

    fun resolveTargetDevice(lens: ActivePhysicalLens): AVCaptureDevice? = when {
        virtualMultiCam != null -> virtualMultiCam
        lens == ActivePhysicalLens.ULTRA_WIDE && ultraWideDevice != null -> ultraWideDevice
        else -> wideDevice ?: ultraWideDevice
    }

    fun resolveDiscreteFallbackDevice(lens: ActivePhysicalLens): AVCaptureDevice? = when {
        lens == ActivePhysicalLens.ULTRA_WIDE && ultraWideDevice != null -> ultraWideDevice
        else -> wideDevice ?: ultraWideDevice
    }
}

private fun discoverIosDualCameraRigForPosition(position: Long): IosDualCameraRig {
    val multiCamDiscovery = AVCaptureDeviceDiscoverySession.discoverySessionWithDeviceTypes(
        deviceTypes = listOf(
            AVCaptureDeviceTypeBuiltInTripleCamera,
            AVCaptureDeviceTypeBuiltInDualWideCamera,
        ),
        mediaType = AVMediaTypeVideo,
        position = position,
    )
    val virtualCam = multiCamDiscovery.devices.filterIsInstance<AVCaptureDevice>().firstOrNull()
    val switchOverZoom = virtualCam
        ?.virtualDeviceSwitchOverVideoZoomFactors
        ?.firstOrNull()
        ?.let { (it as? NSNumber)?.doubleValue }
        ?.takeIf { it.isFinite() && it > 1.05 }
        ?: 2.0

    val discreteDiscovery = AVCaptureDeviceDiscoverySession.discoverySessionWithDeviceTypes(
        deviceTypes = listOf(
            AVCaptureDeviceTypeBuiltInWideAngleCamera,
            AVCaptureDeviceTypeBuiltInUltraWideCamera,
        ),
        mediaType = AVMediaTypeVideo,
        position = position,
    )
    val discreteDevices = discreteDiscovery.devices.filterIsInstance<AVCaptureDevice>()
    val wideDev = discreteDevices.firstOrNull { it.deviceType == AVCaptureDeviceTypeBuiltInWideAngleCamera }
    val ultraWideDev = discreteDevices.firstOrNull { it.deviceType == AVCaptureDeviceTypeBuiltInUltraWideCamera }

    return IosDualCameraRig(
        virtualMultiCam = virtualCam,
        wideSwitchOverZoom = switchOverZoom,
        wideDevice = wideDev,
        ultraWideDevice = ultraWideDev,
        actualIsFront = position == AVCaptureDevicePositionFront,
    )
}

private fun discoverIosDualCameraRig(useFrontCamera: Boolean): IosDualCameraRig {
    val preferredPos = if (useFrontCamera) AVCaptureDevicePositionFront else AVCaptureDevicePositionBack
    val preferred = discoverIosDualCameraRigForPosition(preferredPos)
    if (preferred.primaryDevice != null) return preferred
    val fallbackPos = if (useFrontCamera) AVCaptureDevicePositionBack else AVCaptureDevicePositionFront
    return discoverIosDualCameraRigForPosition(fallbackPos)
}

/**
 * Safely attaches [device] to [session] inside an active `beginConfiguration()` block by probing
 * compatible presets (`640x480 -> 1280x720 -> Medium -> InputPriority`) so virtual multi-cam and
 * discrete ultra-wide inputs are never dropped by an incompatible `640x480` preset.
 *
 * If [device] cannot be attached under any preset, previous inputs and preset are rolled back so
 * the capture session is never left blank with zero inputs.
 */
@OptIn(ExperimentalForeignApi::class)
private fun attachDeviceInputWithPresetFallback(
    session: AVCaptureSession,
    device: AVCaptureDevice,
): Boolean {
    val newInput = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null) ?: return false
    val previousInputs = session.inputs.filterIsInstance<AVCaptureInput>()
    val previousPreset = session.sessionPreset

    for (oldInput in previousInputs) {
        session.removeInput(oldInput)
    }

    val preferredPresets = listOf(
        AVCaptureSessionPreset640x480,
        AVCaptureSessionPreset1280x720,
        AVCaptureSessionPresetMedium,
        AVCaptureSessionPresetInputPriority,
    )

    for (preset in preferredPresets) {
        if (preset != null && session.canSetSessionPreset(preset)) {
            session.sessionPreset = preset
            if (session.canAddInput(newInput)) {
                session.addInput(newInput)
                return true
            }
        }
    }

    // Final fallback without altering preset if session already supports the input directly
    if (session.canAddInput(newInput)) {
        session.addInput(newInput)
        return true
    }

    // Roll back previous preset and inputs so the preview never drops to black
    if (previousPreset != null && session.canSetSessionPreset(previousPreset)) {
        session.sessionPreset = previousPreset
    }
    for (oldInput in previousInputs) {
        if (session.canAddInput(oldInput)) {
            session.addInput(oldInput)
        }
    }
    return false
}

@OptIn(ExperimentalForeignApi::class)
private fun applyVirtualOpticalLens(
    device: AVCaptureDevice,
    targetLens: ActivePhysicalLens,
    wideSwitchOverZoom: Double,
) {
    val desiredZoom = if (targetLens == ActivePhysicalLens.ULTRA_WIDE) 1.0 else wideSwitchOverZoom
    val minZoom = device.minAvailableVideoZoomFactor.coerceAtLeast(1.0)
    val maxZoom = device.maxAvailableVideoZoomFactor.coerceAtLeast(minZoom)
    val clamped = desiredZoom.coerceIn(minZoom, maxZoom)
    if (device.lockForConfiguration(null)) {
        try {
            device.videoZoomFactor = clamped
        } finally {
            device.unlockForConfiguration()
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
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
    val strings = LocalAppStrings.current
    val latestOnPose by rememberUpdatedState(onPose)
    val latestOnPoses by rememberUpdatedState(onPoses)
    val latestLockedTargetFrame by rememberUpdatedState(lockedTargetFrame)
    val latestOnFrameAspectRatio by rememberUpdatedState(onFrameAspectRatio)
    val latestOnCameraInterrupted by rememberUpdatedState(LocalOnCameraInterrupted.current)
    val latestLensMode by rememberUpdatedState(lensMode)
    val latestIsDuoFormFactor by rememberUpdatedState(isDuoFormFactor)
    val latestOnCapabilities by rememberUpdatedState(onDualCameraCapabilitiesChanged)
    val latestOnFrameRotation by rememberUpdatedState(onFrameRotation)

    val rig = remember(useFrontCamera) { discoverIosDualCameraRig(useFrontCamera) }

    if (rig.primaryDevice == null) {
        // iOS Simulator has no hardware camera attached -> Provide interactive simulator test mode ONLY here
        var isSimulating by remember { mutableStateOf(false) }
        var currentPhaseLabel by remember { mutableStateOf("") }
        val simAutoSwitcher = remember { CloseRangeLensAutoSwitcher() }
        var simActiveLens by remember { mutableStateOf(ActivePhysicalLens.WIDE) }

        LaunchedEffect(lensMode, isDuoFormFactor) {
            val decision = simAutoSwitcher.evaluate(
                frame = null,
                nowMs = currentTimeMillis(),
                lensMode = lensMode,
                supportsUltraWide = isDuoFormFactor,
                isDuoFormFactor = isDuoFormFactor,
            )
            simActiveLens = decision.targetLens
            latestOnCapabilities?.invoke(
                DualCameraCapabilities(
                    supportsUltraWide = isDuoFormFactor,
                    isDuoFormFactor = isDuoFormFactor,
                    activeLens = decision.targetLens,
                    lensMode = lensMode,
                    autoSwitchedCloseRange = decision.autoSwitchedCloseRange,
                )
            )
        }

        LaunchedEffect(isSimulating) {
            if (!isSimulating) {
                simAutoSwitcher.reset()
                return@LaunchedEffect
            }
            val sequence = listOf(
                "Standing Qiyam" to { makeSimulatedPoseFrame(0.50f to 0.25f, 0.50f to 0.48f, 0.50f to 0.68f, 0.50f to 0.88f, currentTimeMillis()) },
                "Bowing Ruku" to { makeSimulatedPoseFrame(0.28f to 0.50f, 0.50f to 0.50f, 0.50f to 0.68f, 0.50f to 0.88f, currentTimeMillis()) },
                "Standing Qiyam" to { makeSimulatedPoseFrame(0.50f to 0.25f, 0.50f to 0.48f, 0.50f to 0.68f, 0.50f to 0.88f, currentTimeMillis()) },
                "Prostrating Sajda 1" to { makeSimulatedPoseFrame(0.30f to 0.82f, 0.46f to 0.72f, 0.52f to 0.82f, 0.58f to 0.82f, currentTimeMillis()) },
                "Sitting Jalsa" to { makeSimulatedPoseFrame(0.50f to 0.62f, 0.50f to 0.76f, 0.50f to 0.84f, 0.52f to 0.85f, currentTimeMillis()) },
                "Prostrating Sajda 2" to { makeSimulatedPoseFrame(0.30f to 0.82f, 0.46f to 0.72f, 0.52f to 0.82f, 0.58f to 0.82f, currentTimeMillis()) },
                "Standing Qiyam" to { makeSimulatedPoseFrame(0.50f to 0.25f, 0.50f to 0.48f, 0.50f to 0.68f, 0.50f to 0.88f, currentTimeMillis()) },
            )

            for (rakat in 1..2) {
                for ((label, frameGenerator) in sequence) {
                    currentPhaseLabel = "Rakat $rakat: $label"
                    repeat(11) {
                        val simFrame = frameGenerator()
                        val multiCb = latestOnPoses
                        if (multiCb != null) {
                            multiCb(listOf(simFrame))
                        } else {
                            latestOnPose(simFrame)
                        }
                        if (latestIsDuoFormFactor) {
                            val decision = simAutoSwitcher.evaluate(
                                frame = simFrame,
                                nowMs = simFrame.timestampMs,
                                lensMode = latestLensMode,
                                supportsUltraWide = true,
                                isDuoFormFactor = true,
                            )
                            if (decision.switched || decision.targetLens != simActiveLens) {
                                simActiveLens = decision.targetLens
                                latestOnCapabilities?.invoke(
                                    DualCameraCapabilities(
                                        supportsUltraWide = true,
                                        isDuoFormFactor = true,
                                        activeLens = decision.targetLens,
                                        lensMode = latestLensMode,
                                        autoSwitchedCloseRange = decision.autoSwitchedCloseRange,
                                    )
                                )
                            }
                        }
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
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .padding(24.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF131F37).copy(alpha = 0.90f))
                    .border(1.dp, Color(0xFF00F0FF).copy(alpha = 0.40f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "📷 iOS Simulator Test Mode",
                        color = Color(0xFF00F0FF),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Apple iOS Simulator has no hardware camera. Run an automated AI prayer cycle or use the manual controls below.",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSimulating) Color(0xFFDC2626) else Color(0xFF0284C7))
                            .clickable { isSimulating = !isSimulating }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isSimulating) "⏹ Stop Simulation" else "▶️ Run Simulated Prayer (AI Demo)",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    if (isSimulating) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = currentPhaseLabel,
                            color = Color(0xFF38BDF8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        return
    }

    // Physical iOS Device: Check AVFoundation camera authorization with live foreground refresh
    var authStatus by remember {
        mutableStateOf(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo))
    }

    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val fgObserver = center.addObserverForName(
            name = UIApplicationWillEnterForegroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ ->
            authStatus = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
        }
        onDispose {
            center.removeObserver(fgObserver)
        }
    }

    if (authStatus != AVAuthorizationStatusAuthorized) {
        val isDenied = authStatus == AVAuthorizationStatusDenied || authStatus == AVAuthorizationStatusRestricted
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF070B14)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF131F37).copy(alpha = 0.92f))
                    .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = strings.slide4Title,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = if (isDenied) strings.cameraDeniedHint else strings.slide4Desc,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center,
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(if (isDenied) "camera_open_settings_button" else "camera_request_permission_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0284C7))
                        .clickable {
                            if (isDenied || authStatus != AVAuthorizationStatusNotDetermined) {
                                openIosAppSettings()
                            } else {
                                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { _ ->
                                    dispatch_async(dispatch_get_main_queue()) {
                                        authStatus = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isDenied) strings.openSettings else strings.allowCamera,
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        return
    }

    // Physical iPhone/iPad authorized camera + on-device Apple Vision Neural Engine pose pipeline
    val session = remember { AVCaptureSession() }
    val previewLayer = remember {
        AVCaptureVideoPreviewLayer(session = session).apply {
            videoGravity = AVLayerVideoGravityResizeAspectFill
        }
    }
    val sessionQueue = remember { dispatch_queue_create("com.namazcounter.ios.camera.session", null) }
    val visionQueue = remember { dispatch_queue_create("com.namazcounter.ios.vision.pose", null) }
    val videoOutput = remember {
        AVCaptureVideoDataOutput().apply {
            alwaysDiscardsLateVideoFrames = true
        }
    }
    val orientationLock = remember { PlatformLock() }
    val cachedOrientation = remember { OrientationBox(readActiveInterfaceOrientationOnMain()) }
    val disposedFlag = remember(session) { DisposedFlag() }
    val attachedVirtualCamRef = remember(session) { arrayOfNulls<AVCaptureDevice>(1) }
    val activeConfiguredRigRef = remember(session) { arrayOfNulls<IosDualCameraRig>(1) }
    val delegateAttachedRef = remember(session) { BooleanArray(1) }
    val activeIsFrontLock = remember(session) { PlatformLock() }
    val activeIsFrontRef = remember(session) { BooleanArray(1) { rig.actualIsFront } }
    val lensAutoSwitcher = remember(rig) { CloseRangeLensAutoSwitcher() }
    val latestRig by rememberUpdatedState(rig)
    val latestLensAutoSwitcher by rememberUpdatedState(lensAutoSwitcher)
    val sampleDelegateHolder = remember(session) { arrayOfNulls<VisionPoseSampleDelegate>(1) }
    var autoSwitchedCloseRange by remember(session) { mutableStateOf(false) }

    fun applyPhysicalLensOnSessionQueue(
        targetRig: IosDualCameraRig,
        targetLens: ActivePhysicalLens,
        sampleDelegateRef: VisionPoseSampleDelegate?,
    ) {
        dispatch_async(sessionQueue) {
            if (disposedFlag.isDisposed() || activeConfiguredRigRef[0] != targetRig) return@dispatch_async
            var configOpen = false
            try {
                val attachedVirtual = attachedVirtualCamRef[0]
                if (attachedVirtual != null) {
                    // Seamless optical switch via virtual multi-camera zoom factor (zero frame drop)
                    applyVirtualOpticalLens(attachedVirtual, targetLens, targetRig.wideSwitchOverZoom)
                    return@dispatch_async
                }
                val discreteTarget = targetRig.resolveDiscreteFallbackDevice(targetLens) ?: return@dispatch_async
                val currentInputDevice = session.inputs
                    .filterIsInstance<AVCaptureDeviceInput>()
                    .firstOrNull()
                    ?.device
                if (currentInputDevice == discreteTarget) return@dispatch_async

                session.beginConfiguration()
                configOpen = true
                val attached = attachDeviceInputWithPresetFallback(session, discreteTarget)
                if (attached) {
                    activeIsFrontLock.withLock {
                        activeIsFrontRef[0] = (discreteTarget.position == AVCaptureDevicePositionFront)
                    }
                }
                session.commitConfiguration()
                configOpen = false

                if (attached) {
                    if (sampleDelegateRef != null) {
                        dispatch_async(visionQueue) {
                            if (!disposedFlag.isDisposed()) {
                                sampleDelegateRef.resetReportedAspect()
                            }
                        }
                    }
                    // Discrete input swaps recreate previewLayer.connection -> re-sync video orientation
                    dispatch_async(dispatch_get_main_queue()) {
                        if (!disposedFlag.isDisposed()) {
                            val current = readActiveInterfaceOrientationOnMain()
                            orientationLock.withLock { cachedOrientation.value = current }
                            syncPreviewLayerVideoOrientation(previewLayer, current)
                        }
                    }
                }
            } catch (_: Throwable) {
                if (configOpen) {
                    try {
                        session.commitConfiguration()
                    } catch (_: Throwable) {}
                }
            }
        }
    }

    val sampleDelegate = remember(session) {
        VisionPoseSampleDelegate(
            isFrontCamera = { activeIsFrontLock.withLock { activeIsFrontRef[0] } },
            isDisposed = { disposedFlag.isDisposed() },
            fallbackInterfaceOrientation = { orientationLock.withLock { cachedOrientation.value } },
            onPosesMain = { frames ->
                if (disposedFlag.isDisposed()) return@VisionPoseSampleDelegate
                val multiCb = latestOnPoses
                if (multiCb != null) {
                    multiCb(frames)
                } else {
                    latestOnPose(frames.firstOrNull())
                }

                // Close-range dual-camera auto-switching specifically tuned for iPhone Duo
                // and multi-lens iPhones; tracks ONLY the locked worshipper so bystanders never trigger flips.
                val currentRig = latestRig
                if (currentRig.supportsUltraWide) {
                    val targetFrame = when {
                        latestOnPoses != null -> latestLockedTargetFrame ?: frames.singleOrNull()
                        else -> frames.firstOrNull()
                    }
                    val decision = latestLensAutoSwitcher.evaluate(
                        frame = targetFrame,
                        nowMs = currentTimeMillis(),
                        lensMode = latestLensMode,
                        supportsUltraWide = true,
                        isDuoFormFactor = latestIsDuoFormFactor,
                    )
                    if (decision.switched || decision.autoSwitchedCloseRange != autoSwitchedCloseRange) {
                        autoSwitchedCloseRange = decision.autoSwitchedCloseRange
                        if (decision.switched) {
                            applyPhysicalLensOnSessionQueue(currentRig, decision.targetLens, sampleDelegateHolder[0])
                        }
                        latestOnCapabilities?.invoke(
                            DualCameraCapabilities(
                                supportsUltraWide = true,
                                isDuoFormFactor = latestIsDuoFormFactor,
                                activeLens = decision.targetLens,
                                lensMode = latestLensMode,
                                autoSwitchedCloseRange = decision.autoSwitchedCloseRange,
                            )
                        )
                    }
                }
            },
            onAspectRatioMain = { aspect ->
                if (!disposedFlag.isDisposed()) {
                    latestOnFrameAspectRatio?.invoke(aspect)
                }
            },
        ).also { created ->
            sampleDelegateHolder[0] = created
        }
    }

    // Emit initial & manual lens-mode changes cleanly to hardware and Session HUD
    LaunchedEffect(rig, lensMode, isDuoFormFactor) {
        val decision = lensAutoSwitcher.evaluate(
            frame = null,
            nowMs = currentTimeMillis(),
            lensMode = lensMode,
            supportsUltraWide = rig.supportsUltraWide,
            isDuoFormFactor = isDuoFormFactor,
        )
        autoSwitchedCloseRange = decision.autoSwitchedCloseRange
        if (rig.supportsUltraWide) {
            applyPhysicalLensOnSessionQueue(rig, decision.targetLens, sampleDelegate)
        }
        latestOnCapabilities?.invoke(
            DualCameraCapabilities(
                supportsUltraWide = rig.supportsUltraWide,
                isDuoFormFactor = isDuoFormFactor,
                activeLens = decision.targetLens,
                lensMode = lensMode,
                autoSwitchedCloseRange = decision.autoSwitchedCloseRange,
            )
        )
    }

    // Observe device orientation changes on main queue so Vision uses accurate orientation on iPhone/iPad
    DisposableEffect(Unit) {
        UIDevice.currentDevice.beginGeneratingDeviceOrientationNotifications()
        val center = NSNotificationCenter.defaultCenter
        val orientObs = center.addObserverForName(
            name = UIDeviceOrientationDidChangeNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ ->
            val current = readActiveInterfaceOrientationOnMain()
            val changed = orientationLock.withLock {
                val prev = cachedOrientation.value
                cachedOrientation.value = current
                prev != current
            }
            syncPreviewLayerVideoOrientation(previewLayer, current)
            if (changed) {
                dispatch_async(visionQueue) {
                    sampleDelegateHolder[0]?.resetReportedAspect()
                }
            }
        }
        onDispose {
            center.removeObserver(orientObs)
            UIDevice.currentDevice.endGeneratingDeviceOrientationNotifications()
        }
    }

    // Observe camera hardware interruptions (e.g., FaceTime / phone call / Split View)
    DisposableEffect(session) {
        val center = NSNotificationCenter.defaultCenter
        val interruptedObs = center.addObserverForName(
            name = AVCaptureSessionWasInterruptedNotification,
            `object` = session,
            queue = NSOperationQueue.mainQueue,
        ) { _ ->
            latestOnCameraInterrupted(true)
        }
        val endedObs = center.addObserverForName(
            name = AVCaptureSessionInterruptionEndedNotification,
            `object` = session,
            queue = NSOperationQueue.mainQueue,
        ) { _ ->
            latestOnCameraInterrupted(false)
        }
        onDispose {
            center.removeObserver(interruptedObs)
            center.removeObserver(endedObs)
            latestOnCameraInterrupted(false)
        }
    }

    // Configure & switch camera input on dedicated serial sessionQueue with preset fallback & rollback
    LaunchedEffect(rig) {
        val initialLens = if (latestLensMode == CameraLensMode.ULTRA_WIDE && rig.supportsUltraWide) {
            ActivePhysicalLens.ULTRA_WIDE
        } else {
            ActivePhysicalLens.WIDE
        }
        val targetDevice = rig.resolveTargetDevice(initialLens) ?: return@LaunchedEffect
        dispatch_async(sessionQueue) {
            if (disposedFlag.isDisposed()) return@dispatch_async
            var configOpen = false
            try {
                session.beginConfiguration()
                configOpen = true

                var attachedDevice: AVCaptureDevice? = null
                if (attachDeviceInputWithPresetFallback(session, targetDevice)) {
                    attachedDevice = targetDevice
                } else if (rig.virtualMultiCam != null) {
                    // Virtual multi-cam rejected all presets -> fall back cleanly to discrete lens
                    val fallbackDevice = rig.resolveDiscreteFallbackDevice(initialLens)
                    if (fallbackDevice != null && attachDeviceInputWithPresetFallback(session, fallbackDevice)) {
                        attachedDevice = fallbackDevice
                    }
                }
                if (attachedDevice != null) {
                    attachedVirtualCamRef[0] =
                        if (attachedDevice == rig.virtualMultiCam) attachedDevice else null
                    activeConfiguredRigRef[0] = rig
                    activeIsFrontLock.withLock {
                        activeIsFrontRef[0] = (attachedDevice.position == AVCaptureDevicePositionFront)
                    }
                }

                val existingOutputs = session.outputs
                if (!existingOutputs.contains(videoOutput) && session.canAddOutput(videoOutput)) {
                    session.addOutput(videoOutput)
                }
                if (!delegateAttachedRef[0]) {
                    videoOutput.setSampleBufferDelegate(sampleDelegate, queue = visionQueue)
                    delegateAttachedRef[0] = true
                }
                dispatch_async(visionQueue) {
                    if (!disposedFlag.isDisposed()) {
                        sampleDelegate.resetReportedAspect()
                    }
                }

                session.commitConfiguration()
                configOpen = false

                val attachedVirtual = attachedVirtualCamRef[0]
                if (attachedDevice != null && attachedVirtual != null) {
                    applyVirtualOpticalLens(attachedVirtual, initialLens, rig.wideSwitchOverZoom)
                }
                if (!disposedFlag.isDisposed() && !session.isRunning()) {
                    session.startRunning()
                }
                dispatch_async(dispatch_get_main_queue()) {
                    if (!disposedFlag.isDisposed()) {
                        val current = readActiveInterfaceOrientationOnMain()
                        orientationLock.withLock { cachedOrientation.value = current }
                        syncPreviewLayerVideoOrientation(previewLayer, current)
                    }
                }
            } catch (_: Throwable) {
                if (configOpen) {
                    try {
                        session.commitConfiguration()
                    } catch (_: Throwable) {}
                }
            }
        }
    }

    // Stop camera cleanly on sessionQueue when leaving CameraPoseView
    DisposableEffect(session) {
        onDispose {
            disposedFlag.markDisposed()
            dispatch_async(sessionQueue) {
                try {
                    videoOutput.setSampleBufferDelegate(null, queue = null)
                    if (session.isRunning()) {
                        session.stopRunning()
                    }
                    session.beginConfiguration()
                    session.inputs.filterIsInstance<AVCaptureInput>().forEach { session.removeInput(it) }
                    session.commitConfiguration()
                } catch (_: Throwable) {}
            }
        }
    }

    UIKitView(
        factory = {
            CameraPreviewContainerView(previewLayer) { orientation ->
                val changed = orientationLock.withLock {
                    val prev = cachedOrientation.value
                    cachedOrientation.value = orientation
                    prev != orientation
                }
                if (changed) {
                    val rotDeg = when (orientation) {
                        UIInterfaceOrientationLandscapeRight -> 90
                        UIInterfaceOrientationPortraitUpsideDown -> 180
                        UIInterfaceOrientationLandscapeLeft -> 270
                        else -> 0
                    }
                    latestOnFrameRotation?.invoke(rotDeg)
                    dispatch_async(visionQueue) {
                        sampleDelegateHolder[0]?.resetReportedAspect()
                    }
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    )
}
