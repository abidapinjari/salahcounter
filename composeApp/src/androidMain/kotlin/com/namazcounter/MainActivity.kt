package com.namazcounter

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.namazcounter.platform.ActionGraphStorage
import com.namazcounter.platform.AndroidPhoneWatchSyncAdapter
import com.namazcounter.platform.AndroidSensorServiceBus
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.PhoneDebugRecorder
import com.namazcounter.platform.PlatformFeedback
import com.namazcounter.platform.PlatformStoreActions
import com.namazcounter.ui.App

class MainActivity : ComponentActivity() {
    private val updateResultLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) {
        // Flexible update download completion is observed via InstallStateUpdatedListener.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AppPreferences.init(applicationContext)
        PlatformFeedback.init(applicationContext)
        PhoneDebugRecorder.init(applicationContext)
        ActionGraphStorage.init(applicationContext)
        PlatformStoreActions.init(applicationContext)
        PlatformStoreActions.attachActivity(this, updateResultLauncher)
        AndroidSensorServiceBus.init(applicationContext)
        AndroidPhoneWatchSyncAdapter.init(applicationContext)
        setContent { App() }
    }

    private var volumeUpLongPressed: Boolean = false

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP &&
            PhoneDebugRecorder.isDebugBuild &&
            PhoneDebugRecorder.isRecording
        ) {
            if (event != null && event.repeatCount == 0) {
                volumeUpLongPressed = false
                event.startTracking()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP &&
            PhoneDebugRecorder.isDebugBuild &&
            PhoneDebugRecorder.isRecording
        ) {
            volumeUpLongPressed = true
            PhoneDebugRecorder.markGroundTruth("RAKAT_DONE")
            PlatformFeedback.rakatCounted()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP &&
            PhoneDebugRecorder.isDebugBuild &&
            PhoneDebugRecorder.isRecording
        ) {
            if (!volumeUpLongPressed && (event == null || !event.isCanceled)) {
                PhoneDebugRecorder.markGroundTruth("M")
                PlatformFeedback.calibrated()
            }
            volumeUpLongPressed = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        AndroidPhoneWatchSyncAdapter.refreshConnection()
        PlatformStoreActions.refreshDownloadedUpdateState()
    }

    override fun onDestroy() {
        PlatformStoreActions.detachActivity(this)
        AndroidPhoneWatchSyncAdapter.shutdown()
        super.onDestroy()
    }
}
