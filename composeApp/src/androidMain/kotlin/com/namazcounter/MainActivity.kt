package com.namazcounter

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.namazcounter.platform.AndroidPhoneWatchSyncAdapter
import com.namazcounter.platform.AndroidSensorServiceBus
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.PlatformFeedback
import com.namazcounter.platform.PlatformStoreActions
import com.namazcounter.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AppPreferences.init(applicationContext)
        PlatformFeedback.init(applicationContext)
        PlatformStoreActions.init(applicationContext)
        AndroidSensorServiceBus.init(applicationContext)
        AndroidPhoneWatchSyncAdapter.init(applicationContext)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { App() }
    }

    override fun onResume() {
        super.onResume()
        AndroidPhoneWatchSyncAdapter.refreshConnection()
    }

    override fun onDestroy() {
        AndroidPhoneWatchSyncAdapter.shutdown()
        super.onDestroy()
    }
}
