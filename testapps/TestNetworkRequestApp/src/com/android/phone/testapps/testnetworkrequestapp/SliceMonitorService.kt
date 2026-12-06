/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.phone.testapps.testnetworkrequestapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat

class SliceMonitorService : Service() {
    private val TAG = "SliceMonitorService"

    companion object {
        const val ACTION_START = "com.android.phone.testapps.testnetworkrequestapp.action.START"
        const val ACTION_STOP = "com.android.phone.testapps.testnetworkrequestapp.action.STOP"
        const val ACTION_SIMULATE_CONNECT =
            "com.android.phone.testapps.testnetworkrequestapp." +
            "action.SIMULATE_CONNECT"
        const val ACTION_SIMULATE_DISCONNECT =
            "com.android.phone.testapps.testnetworkrequestapp." +
            "action.SIMULATE_DISCONNECT"

        private const val NOTIFICATION_CHANNEL_ID = "slice_monitor_channel"
        private const val FOREGROUND_NOTIF_ID = 1
        private const val SUMMARY_NOTIF_ID = 2
        private const val POLL_INTERVAL_MS = 2000L
    }

    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var collector: SliceDataCollector
    private lateinit var overlayManager: SliceOverlayManager
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

    private val handler = Handler(Looper.getMainLooper())
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    // State variables
    var isMonitoring = false
    private var activeIface: String? = null
    private var activeSliceType: String? = null
    private var activeSliceNetwork: Network? = null
    private var activeSubId = -1
    private var sessionStartTime = 0L
    private var rxBaseline = 0L
    private var txBaseline = 0L
    var isSimulated = false
    @Volatile
    private var sessionUidMap = java.util.Collections.synchronizedMap(mutableMapOf<Int, String>())

    var lastCompletedSessionInfo: SliceInfo? = null
        private set

    fun clearLastCompletedSessionInfo() {
        lastCompletedSessionInfo = null
    }

    // Real-Time listener and cache
    interface SliceStatsListener {
        fun onStatsUpdated(info: SliceInfo)
        fun onSliceDisconnected(finalInfo: SliceInfo)
    }
    private var statsListener: SliceStatsListener? = null
    private var lastPolledInfo: SliceInfo? = null

    fun setStatsListener(listener: SliceStatsListener?) {
        this.statsListener = listener
        // If a listener connects while we are active, send the last known stats immediately
        if (listener != null && activeIface != null) {
            lastPolledInfo?.let { listener.onStatsUpdated(it) }
        }
    }

    // Polling runnable
    private val pollRunnable = object : Runnable {
        override fun run() {
            val iface = activeIface
            if (iface != null && isMonitoring) {
                updateStats(iface)
                handler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    inner class LocalBinder : Binder() {
        fun getService(): SliceMonitorService = this@SliceMonitorService
    }

    private val binder = LocalBinder()

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate")
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        collector = SliceDataCollector(this)
        overlayManager = SliceOverlayManager(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        Log.d(TAG, "onStartCommand: action=$action")

        when (action) {
            ACTION_START -> startMonitoringService()
            ACTION_STOP -> stopMonitoringService()
            ACTION_SIMULATE_CONNECT -> startSimulation()
            ACTION_SIMULATE_DISCONNECT -> stopSimulation()
        }

        return START_STICKY
    }

    private fun startMonitoringService() {
        if (isMonitoring && !isSimulated) return
        Log.d(TAG, "Starting monitoring service")
        isMonitoring = true
        isSimulated = false

        // Start as foreground service
        startForeground(
            FOREGROUND_NOTIF_ID,
            buildForegroundNotification("Listening for active network slices...")
        )

        // Register Network Callback (General for Wi-Fi/Cellular testing)
        val request = NetworkRequest.Builder().clearCapabilities().build()

        networkCallback = object : ConnectivityManager.NetworkCallback() {
            private var lastActiveNetwork: Network? = null

            override fun onCapabilitiesChanged(network: Network, nc: NetworkCapabilities) {
                if (isSlicingNetwork(nc)) {
                    val lp = connectivityManager.getLinkProperties(network)
                    val iface = lp?.interfaceName
                    val sliceType = getSliceType(nc)
                    if (iface != null) {
                        if (activeIface == null ||
                            lastActiveNetwork != network ||
                            activeIface != iface
                        ) {
                            lastActiveNetwork = network
                            activeSliceNetwork = network
                            val subIds = nc.subscriptionIds
                            val subId = if (subIds.isNotEmpty()) subIds.iterator().next() else -1
                            handler.post { handleSliceConnected(iface, sliceType, subId) }
                        } else if (activeSliceType != sliceType) {
                            val subIds = nc.subscriptionIds
                            val subId = if (subIds.isNotEmpty()) subIds.iterator().next() else -1
                            handler.post { handleSliceCapabilitiesUpdated(sliceType, subId) }
                        }
                    }
                } else {
                    if (lastActiveNetwork == network) {
                        lastActiveNetwork = null
                        handler.post { handleSliceDisconnected() }
                    }
                }
            }

            override fun onLost(network: Network) {
                if (lastActiveNetwork == network) {
                    lastActiveNetwork = null
                    handler.post { handleSliceDisconnected() }
                }
            }
        }

        networkCallback?.let {
            connectivityManager.registerNetworkCallback(request, it)
            Log.d(TAG, "NetworkCallback registered")
        }
    }

    private fun stopMonitoringService() {
        Log.d(TAG, "Stopping monitoring service")
        cleanupCallback()
        handleSliceDisconnected()
        isMonitoring = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startSimulation() {
        if (isMonitoring && !isSimulated) {
            Log.w(TAG, "Cannot simulate while real monitoring is active")
            return
        }
        Log.d(TAG, "Starting simulation mode")
        isMonitoring = true
        isSimulated = true

        startForeground(
            FOREGROUND_NOTIF_ID,
            buildForegroundNotification("Simulating network slice...")
        )

        // Fake connection
        handleSliceConnected("rmnet_sim0", "Low Latency (Sim)", -1)

        // Start generating simulated updates
        handler.post(simulateUpdateRunnable)
    }

    private fun stopSimulation() {
        if (!isSimulated) return
        Log.d(TAG, "Stopping simulation mode")
        handler.removeCallbacks(simulateUpdateRunnable)
        handleSliceDisconnected()
        isMonitoring = false
        isSimulated = false
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun handleSliceConnected(iface: String, sliceType: String, subId: Int) {
        if (activeIface == iface && activeSliceType == sliceType && activeSubId == subId) return
        Log.d(TAG, "Slice connected on interface: $iface, type: $sliceType, subId: $subId")
        activeIface = iface
        activeSliceType = sliceType
        activeSubId = subId
        sessionStartTime = System.currentTimeMillis()
        sessionUidMap = java.util.Collections.synchronizedMap(mutableMapOf<Int, String>())

        // Set baselines
        rxBaseline = TrafficStats.getRxBytes(iface)
        txBaseline = TrafficStats.getTxBytes(iface)
        // Handle TrafficStats returning UNSUPPORTED (-1)
        if (rxBaseline < 0) rxBaseline = 0
        if (txBaseline < 0) txBaseline = 0

        updateForegroundNotification("Slice active on $iface ($sliceType)")
        overlayManager.show(iface, sliceType)

        // Start polling
        handler.removeCallbacks(pollRunnable)
        handler.post(pollRunnable)
    }

    private fun handleSliceCapabilitiesUpdated(sliceType: String, subId: Int) {
        if (activeSliceType == sliceType && activeSubId == subId) return
        Log.d(
            TAG,
            "Slice capabilities updated on interface: $activeIface, " +
            "new type: $sliceType, subId: $subId"
        )
        activeSliceType = sliceType
        activeSubId = subId

        updateForegroundNotification("Slice active on $activeIface ($sliceType)")
        overlayManager.show(activeIface ?: "", sliceType)
    }

    private fun handleSliceDisconnected() {
        val iface = activeIface ?: return
        val sliceType = activeSliceType ?: "Unknown"
        Log.d(TAG, "Slice disconnected from interface: $iface")

        // Capture TrafficStats IMMEDIATELY before interface is gone
        val finalRxImmediate = TrafficStats.getRxBytes(iface)
        val finalTxImmediate = TrafficStats.getTxBytes(iface)
        Log.d(
            TAG,
            "Immediate final stats: Rx=$finalRxImmediate, Tx=$finalTxImmediate " +
            "(baseline: Rx=$rxBaseline, Tx=$txBaseline)"
        )

        handler.removeCallbacks(pollRunnable)
        overlayManager.hide()

        // Collect final stats for summary
        val now = System.currentTimeMillis()

        if (isSimulated) {
            val meetUsage = simAppUsage.getOrDefault(10086, LongArray(2))
            val waUsage = simAppUsage.getOrDefault(10087, LongArray(2))
            val appsList = listOf(
                AppUsage(
                    10086, "Google Meet (Sim)", "com.google.android.apps.tachyon",
                    meetUsage[0], meetUsage[1], "Unified Comm"
                ),
                AppUsage(
                    10087, "WhatsApp (Sim)", "com.whatsapp",
                    waUsage[0], waUsage[1], "Unified Comm"
                )
            )
            val finalSessionInfo = SliceInfo(iface, sliceType, simRx, simTx, appsList)
            lastCompletedSessionInfo = finalSessionInfo

            showSummaryNotification(iface, sliceType, simRx, simTx, appsList)
            statsListener?.onSliceDisconnected(finalSessionInfo)

            activeIface = null
            activeSliceType = null
            activeSliceNetwork = null
            activeSubId = -1
            lastPolledInfo = null
            updateForegroundNotification("Listening for active network slices...")
        } else {
            val startTime = sessionStartTime
            val subId = activeSubId
            val baselineRx = rxBaseline
            val baselineTx = txBaseline
            val uidsMap = sessionUidMap
            val capturedLastPolledInfo = lastPolledInfo

            // Run stats collection one last time synchronously for final report
            executor.execute {
                try {
                    Thread.sleep(200)
                } catch (e: InterruptedException) {
                    Log.e(TAG, "Final flush sleep interrupted", e)
                }
                val finalInfo = collector.collectSliceUsage(
                    iface, sliceType, startTime, now, uidsMap, subId
                )

                val sessionRx = when {
                    finalRxImmediate >= baselineRx -> finalRxImmediate - baselineRx
                    capturedLastPolledInfo != null -> capturedLastPolledInfo.totalRx
                    else -> Math.max(0, finalInfo.totalRx - baselineRx)
                }
                val sessionTx = when {
                    finalTxImmediate >= baselineTx -> finalTxImmediate - baselineTx
                    capturedLastPolledInfo != null -> capturedLastPolledInfo.totalTx
                    else -> Math.max(0, finalInfo.totalTx - baselineTx)
                }

                val finalAppUsages = if (
                    finalInfo.appUsages.isEmpty() && capturedLastPolledInfo != null
                ) {
                    Log.d(
                        TAG,
                        "Final query returned empty apps, falling back to last polled apps: " +
                        "${capturedLastPolledInfo.appUsages.size} apps"
                    )
                    capturedLastPolledInfo.appUsages
                } else {
                    finalInfo.appUsages
                }

                val finalSessionInfo = SliceInfo(
                    iface, sliceType, sessionRx, sessionTx, finalAppUsages
                )

                handler.post {
                    lastCompletedSessionInfo = finalSessionInfo
                    showSummaryNotification(iface, sliceType, sessionRx, sessionTx, finalAppUsages)
                    statsListener?.onSliceDisconnected(finalSessionInfo)

                    activeIface = null
                    activeSliceType = null
                    activeSliceNetwork = null
                    activeSubId = -1
                    lastPolledInfo = null
                    updateForegroundNotification("Listening for active network slices...")
                }
            }
        }
    }

    private fun updateStats(iface: String) {
        if (isSimulated) return // Simulation handles its own updates

        val startTime = sessionStartTime
        val endTime = System.currentTimeMillis()
        val sliceType = activeSliceType ?: "Unknown"
        val subId = activeSubId
        val baselineRx = rxBaseline
        val baselineTx = txBaseline
        val uidsMap = sessionUidMap

        // Query in background executor to avoid blocking main thread
        executor.execute {
            val info = collector.collectSliceUsage(
                iface, sliceType, startTime, endTime, uidsMap, subId
            )
            val sessionRx = Math.max(0, info.totalRx - baselineRx)
            val sessionTx = Math.max(0, info.totalTx - baselineTx)
            val sessionInfo = SliceInfo(iface, sliceType, sessionRx, sessionTx, info.appUsages)

            handler.post {
                lastPolledInfo = sessionInfo
                overlayManager.updateData(sessionRx, sessionTx, info.appUsages)
                statsListener?.onStatsUpdated(sessionInfo)
            }
        }
    }

    // Simulation support: dynamically generate data
    private var simRx = 0L
    private var simTx = 0L
    private val simAppUsage = mutableMapOf<Int, LongArray>() // UID -> [Rx, Tx]

    private val simulateUpdateRunnable = object : Runnable {
        override fun run() {
            if (!isSimulated || activeIface == null) return

            // Add some random bytes
            val rxDelta = (100000..500000).random().toLong()
            val txDelta = (20000..100000).random().toLong()
            simRx += rxDelta
            simTx += txDelta

            // Distribute to fake apps
            // Google Meet (10086) gets 70%
            // WhatsApp (10087) gets 30%
            val meetUsage = simAppUsage.getOrPut(10086) { LongArray(2) }
            meetUsage[0] += (rxDelta * 0.7).toLong()
            meetUsage[1] += (txDelta * 0.7).toLong()

            val waUsage = simAppUsage.getOrPut(10087) { LongArray(2) }
            waUsage[0] += (rxDelta * 0.3).toLong()
            waUsage[1] += (txDelta * 0.3).toLong()

            val appsList = listOf(
                AppUsage(
                    10086, "Google Meet (Sim)", "com.google.android.apps.tachyon",
                    meetUsage[0], meetUsage[1], "Unified Comm"
                ),
                AppUsage(
                    10087, "WhatsApp (Sim)", "com.whatsapp",
                    waUsage[0], waUsage[1], "Unified Comm"
                )
            )

            val sessionInfo = SliceInfo(
                activeIface ?: "rmnet_sim0",
                activeSliceType ?: "Low Latency (Sim)",
                simRx, simTx, appsList
            )
            lastPolledInfo = sessionInfo
            overlayManager.updateData(simRx, simTx, appsList)
            statsListener?.onStatsUpdated(sessionInfo)

            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }



    private fun cleanupCallback() {
        networkCallback?.let {
            connectivityManager.unregisterNetworkCallback(it)
            Log.d(TAG, "NetworkCallback unregistered in cleanup")
        }
        networkCallback = null
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy")
        cleanupCallback()
        handler.removeCallbacks(pollRunnable)
        handler.removeCallbacks(simulateUpdateRunnable)
        executor.shutdown()
        overlayManager.hide()
    }

    // Notifications Helpers
    private fun createNotificationChannel() {
        val name = "Slice Monitor Service"
        val descriptionText = "Notifications for slice usage monitoring"
        val importance = NotificationManager.IMPORTANCE_LOW
        val channel = NotificationChannel(NOTIFICATION_CHANNEL_ID, name, importance).apply {
            description = descriptionText
        }
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildForegroundNotification(contentText: String): Notification {
        val pendingIntent: PendingIntent = Intent(this, MainActivity::class.java)
            .let { notificationIntent ->
            PendingIntent.getActivity(this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE)
        }

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Slice Monitor Active")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_info_details) // Use system default icon
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateForegroundNotification(contentText: String) {
        val notification = buildForegroundNotification(contentText)
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        notificationManager.notify(FOREGROUND_NOTIF_ID, notification)
    }

    private fun showSummaryNotification(
        iface: String,
        sliceType: String,
        totalRx: Long,
        totalTx: Long,
        apps: List<AppUsage>
    ) {
        val totalStr = formatBytes(totalRx + totalTx)

        val appBreakdown = StringBuilder()
        if (apps.isNotEmpty()) {
            appBreakdown.append("\n\nApp Breakdown:")
            apps.forEach { app ->
                appBreakdown.append("\n• ${app.appName}: ${formatBytes(app.rxBytes + app.txBytes)}")
            }
        }

        val contentText = "Interface $iface ($sliceType) disconnected.\n" +
            "Session Total: $totalStr (Rx: ${formatBytes(totalRx)}, " +
            "Tx: ${formatBytes(totalTx)})\n$appBreakdown"

        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Slice Session Summary")
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setContentText("Session Total: $totalStr")
            .setSmallIcon(android.R.drawable.ic_menu_report_image)
            .setAutoCancel(true)
            .build()

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        notificationManager.notify(SUMMARY_NOTIF_ID, notification)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val exp = (Math.log(bytes.toDouble()) / Math.log(1024.0)).toInt()
        val pre = "KMGTPE"[exp - 1]
        return String.format("%.1f %sB", bytes / Math.pow(1024.0, exp.toDouble()), pre)
    }
}
