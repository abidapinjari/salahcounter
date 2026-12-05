package com.namazcounter.platform

import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * Background Play Services Wearable listener on the Phone companion app.
 * Receives Watch completed sessions (`/rakaat/session/<id>`), live mirror updates (`/rakaat/live_mirror`),
 * and opt-in diagnostic CSV channels (`/rakaat/debug_trace/<id>`) even when MainActivity is closed.
 */
class PhoneWearableListenerService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        AndroidPhoneWatchSyncAdapter.ensureContext(applicationContext)
        AndroidPhoneWatchSyncAdapter.onDataChanged(dataEvents)
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        AndroidPhoneWatchSyncAdapter.ensureContext(applicationContext)
        AndroidPhoneWatchSyncAdapter.onMessageReceived(messageEvent)
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        AndroidPhoneWatchSyncAdapter.ensureContext(applicationContext)
        AndroidPhoneWatchSyncAdapter.handleChannelOpened(channel)
    }
}
