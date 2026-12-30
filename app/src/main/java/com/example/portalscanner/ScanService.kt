package com.example.portalscanner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

object ScanBus {
    val results = mutableListOf<ScanResult>()
    var currentPortal: String = ""
    var startMac: String = ""
    var endMac: String = ""
    var lastScannedMac: String = ""
    var progressText: String = "Idle"
    var percent: Int = 0
    var scanning: Boolean = false
    var paused: Boolean = false
    var onUpdate: (() -> Unit)? = null
    val cancelled = AtomicBoolean(false)

    fun emit() { onUpdate?.invoke() }

    fun reset() {
        results.clear()
        currentPortal = ""
        startMac = ""
        endMac = ""
        lastScannedMac = ""
        progressText = "Idle"
        percent = 0
        scanning = false
        paused = false
        cancelled.set(false)
    }
}

class ScanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private val CHANNEL_ID = "scan_channel"
    private val FG_ID = 1001
    private val RESULT_ID = 1002

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Portal Scanner",
                NotificationManager.IMPORTANCE_LOW
            )
            ch.description = "Scan progress and results"
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun fgNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Portal Scanner")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val portal = intent?.getStringExtra("portal") ?: return START_NOT_STICKY
        val prefix = intent.getStringExtra("prefix") ?: "00:1A:79"
        val startHex = intent.getIntExtra("startHex", 0)
        val endHex = intent.getIntExtra("endHex", 255)
        val concurrency = intent.getIntExtra("concurrency", 4)
        val delayMs = intent.getLongExtra("delayMs", 400L)
        val startMac = intent.getStringExtra("startMac") ?: ""
        val endMac = intent.getStringExtra("endMac") ?: ""

        startForeground(FG_ID, fgNotification("Starting scan..."))

        ScanBus.reset()
        ScanBus.currentPortal = portal
        ScanBus.startMac = startMac
        ScanBus.endMac = endMac
        ScanBus.scanning = true
        ScanBus.paused = false
        ScanBus.emit()

        val scanner = StalkerScanner()
        job?.cancel()
        job = scope.launch {
            scanner.scanRange(
                portal = portal,
                prefix = prefix,
                startHex = startHex,
                endHex = endHex,
                concurrency = concurrency,
                delayMs = delayMs,
                onProgress = { tested, total, pct, mac ->
                    ScanBus.percent = pct
                    ScanBus.lastScannedMac = mac
                    ScanBus.progressText = "Tested $tested/$total ($pct%) | $mac"
                    ScanBus.emit()
                    val nm = getSystemService(NotificationManager::class.java)
                    val state = if (ScanBus.paused) "Paused" else "Scanning"
                    nm.notify(FG_ID, fgNotification("$state $pct% — found ${ScanBus.results.size}"))
                },
                onValidFound = { r ->
                    ScanBus.results.add(r)
                    ScanBus.emit()
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.notify(
                        RESULT_ID,
                        NotificationCompat.Builder(this@ScanService, CHANNEL_ID)
                            .setContentTitle("Valid MAC found!")
                            .setContentText("${r.mac} — Expires: ${r.expires.ifEmpty { "n/a" }}")
                            .setSmallIcon(android.R.drawable.stat_notify_chat)
                            .setAutoCancel(true)
                            .build()
                    )
                },
                isPaused = { ScanBus.paused },
                isCancelled = { ScanBus.cancelled.get() }
            )
            ScanBus.scanning = false
            ScanBus.paused = false
            ScanBus.progressText = "Done — Found ${ScanBus.results.size}"
            ScanBus.percent = 100
            ScanBus.emit()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
