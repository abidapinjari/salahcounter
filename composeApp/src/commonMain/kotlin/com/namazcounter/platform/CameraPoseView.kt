package com.namazcounter.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.namazcounter.domain.PoseFrame

/**
 * Live camera preview that runs pose estimation on-device and reports one [PoseFrame] per
 * analysed camera frame (or null when nobody is detected).
 */
@Composable
expect fun CameraPoseView(
    modifier: Modifier,
    useFrontCamera: Boolean,
    onPose: (PoseFrame?) -> Unit,
)

expect fun currentTimeMillis(): Long
