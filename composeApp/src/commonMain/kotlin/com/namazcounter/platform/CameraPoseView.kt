package com.namazcounter.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.namazcounter.domain.PoseFrame

/**
 * Live camera preview that runs pose estimation on-device and reports detected [PoseFrame]s per
 * analysed camera frame (up to 4 simultaneous people for multi-person worshipper selection).
 */
@Composable
expect fun CameraPoseView(
    modifier: Modifier,
    useFrontCamera: Boolean,
    onPose: (PoseFrame?) -> Unit,
    onPoses: ((List<PoseFrame>) -> Unit)? = null,
    lockedTargetFrame: PoseFrame? = null,
    onFrameAspectRatio: ((Float) -> Unit)? = null,
)
