package com.namazcounter.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.namazcounter.domain.CameraLensMode
import com.namazcounter.domain.DualCameraCapabilities
import com.namazcounter.domain.PoseFrame

/**
 * Live camera preview that runs pose estimation on-device and reports detected [PoseFrame]s per
 * analysed camera frame (up to 4 simultaneous people for multi-person worshipper selection).
 *
 * Supports dual-camera Wide (1x) / Ultra-Wide (0.5x) toggling and close-range auto-switching
 * (tailored for iPhone Duo form factors and multi-lens camera hardware).
 */
@Composable
expect fun CameraPoseView(
    modifier: Modifier,
    useFrontCamera: Boolean,
    onPose: (PoseFrame?) -> Unit,
    onPoses: ((List<PoseFrame>) -> Unit)? = null,
    lockedTargetFrame: PoseFrame? = null,
    onFrameAspectRatio: ((Float) -> Unit)? = null,
    lensMode: CameraLensMode = CameraLensMode.AUTO,
    isDuoFormFactor: Boolean = false,
    onDualCameraCapabilitiesChanged: ((DualCameraCapabilities) -> Unit)? = null,
    onFrameRotation: ((Int) -> Unit)? = null,
)
