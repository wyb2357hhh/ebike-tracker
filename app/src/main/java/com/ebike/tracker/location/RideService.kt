package com.ebike.tracker.location

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ebike.tracker.EbikeApp
import com.ebike.tracker.MainActivity
import com.ebike.tracker.R
import com.ebike.tracker.data.RideRepository
import com.ebike.tracker.data.RideStatus
import com.ebike.tracker.diag.DiagLog
import com.ebike.tracker.diag.DeviceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class RideService : Service() {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1)
    )

    private lateinit var locationManager: LocationManager
    private lateinit var repository: RideRepository

    private var rideId: Long = 0L
    private var startTime: Long = 0L
    private var distanceM: Double = 0.0
    private var sampleTotal: Int = 0
    private var lastValid: Location? = null
    private var lastNotificationAt: Long = 0L
    private var listening: Boolean = false
    private var stopping: Boolean = false
    private var tickerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var firstFixAt: Long = 0L
    private var lastFixTime: Long = 0L
    private var rejectedFixes: Int = 0
    private var gapCount: Int = 0
    private var maxGapS: Double = 0.0
    private var lastProgressLogAt: Long = 0L
    private var loggedSpeedFallback: Boolean = false
    private var screenReceiver: BroadcastReceiver? = null

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location)
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        override fun onProviderEnabled(provider: String) = Unit

        override fun onProviderDisabled(provider: String) {
            RecordingState.error.value = "GPS 被关闭，记录可能中断"
            DiagLog.log("gps", "provider disabled: $provider")
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = (application as EbikeApp).repository
        locationManager = getSystemService(LocationManager::class.java)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val id = intent.getLongExtra(EXTRA_RIDE_ID, 0L)
                if (id > 0 && !listening && !stopping) {
                    startRecording(id)
                }
            }

            ACTION_STOP -> stopRecording()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startRecording(id: Long) {
        rideId = id
        startTime = System.currentTimeMillis()
        firstFixAt = 0L
        lastFixTime = 0L
        rejectedFixes = 0
        gapCount = 0
        maxGapS = 0.0
        lastProgressLogAt = 0L
        loggedSpeedFallback = false
        RecordingState.begin(id, startTime)

        val gpsEnabled = runCatching {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)
        DiagLog.log(
            "ride",
            "start id=$id ${DeviceInfo.deviceModel()} android=${Build.VERSION.RELEASE} " +
                "gpsEnabled=$gpsEnabled battery=${batteryPercent()}%"
        )
        DiagLog.log(
            "env",
            DeviceInfo.environmentSummary(this).replace("\n", " | ")
        )
        registerScreenReceiver()

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification("准备定位…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        )

        acquireWakeLock()
        listening = true
        startTicker()
        startLocationUpdates()
    }

    private fun batteryPercent(): Int = runCatching {
        getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }.getOrDefault(-1)

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val elapsed = ((System.currentTimeMillis() - startTime) / 1000L).coerceAtLeast(0L)
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> DiagLog.log("screen", "off elapsed=${elapsed}s")
                    Intent.ACTION_SCREEN_ON -> DiagLog.log("screen", "on elapsed=${elapsed}s")
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            screenReceiver = receiver
        }
    }

    private fun unregisterScreenReceiver() {
        screenReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        screenReceiver = null
    }

    private fun startLocationUpdates() {
        val fineGranted = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!fineGranted) {
            RecordingState.error.value = "没有精确定位权限"
            DiagLog.log("gps", "start aborted: fine location not granted")
            stopRecording()
            return
        }

        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            RecordingState.error.value = "系统 GPS 未开启，记录会等待定位"
            DiagLog.log("gps", "GPS provider disabled at start")
        }

        try {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                0f,
                listener,
                Looper.getMainLooper()
            )
        } catch (exception: SecurityException) {
            RecordingState.error.value = "定位权限被拒绝"
            DiagLog.log("gps", "SecurityException requesting updates: ${exception.message}")
            stopRecording()
        } catch (exception: IllegalArgumentException) {
            RecordingState.error.value = "这台设备没有 GPS 定位"
            DiagLog.log("gps", "IllegalArgumentException requesting updates: ${exception.message}")
            stopRecording()
        }
    }

    private fun handleLocation(location: Location) {
        if (!listening || stopping) return

        val timestamp = if (location.time > 0L) location.time else System.currentTimeMillis()
        val accuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else 999.0
        val bearing = if (location.hasBearing()) location.bearing.toDouble() else 0.0
        val altitude = if (location.hasAltitude()) location.altitude else 0.0

        val previous = lastValid
        val dt = if (previous != null) (timestamp - previous.time) / 1000.0 else 0.0
        val step = if (previous != null) previous.distanceTo(location).toDouble() else 0.0
        val derivedSpeed = if (dt in 0.2..6.0 && step in 0.4..80.0) step / dt else 0.0
        val speed = if (location.hasSpeed() && location.speed >= 0f) {
            location.speed.toDouble()
        } else {
            derivedSpeed
        }
        val elapsed = ((timestamp - startTime) / 1000L).coerceAtLeast(0L)

        if (firstFixAt == 0L) {
            firstFixAt = timestamp
            DiagLog.log(
                "gps",
                "first fix elapsed=${elapsed}s delay=${one((timestamp - startTime) / 1000.0)}s " +
                    "acc=${one(accuracy)}m speed=${one(speed * 3.6)}km/h"
            )
        }
        if (lastFixTime > 0L) {
            val gapS = (timestamp - lastFixTime) / 1000.0
            if (gapS > 3.0) {
                gapCount += 1
                maxGapS = maxOf(maxGapS, gapS)
                DiagLog.log("gps", "gap ${one(gapS)}s at elapsed=${elapsed}s")
            }
        }
        lastFixTime = timestamp

        if (accuracy > 40.0) rejectedFixes += 1
        if (!location.hasSpeed() && !loggedSpeedFallback && derivedSpeed > 0.0) {
            loggedSpeedFallback = true
            DiagLog.log("gps", "speed not provided by GPS, using position-derived speed")
        }

        if (accuracy <= 40.0) {
            if (previous != null && dt in 0.2..6.0 && step in 0.4..80.0) {
                distanceM += step
            }
            lastValid = location
        }

        sampleTotal += 1
        RecordingState.update(elapsed, distanceM, speed, sampleTotal)

        scope.launch {
            repository.addSample(
                rideId = rideId,
                t = timestamp,
                lat = location.latitude,
                lon = location.longitude,
                speedMps = speed,
                accuracyM = accuracy,
                bearingDeg = bearing,
                altitudeM = altitude
            )
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastProgressLogAt >= 30_000L) {
            lastProgressLogAt = now
            DiagLog.log(
                "gps",
                "progress elapsed=${elapsed}s fixes=$sampleTotal rejected=$rejectedFixes " +
                    "dist=${two(distanceM / 1000.0)}km speed=${one(speed * 3.6)}km/h " +
                    "acc=${one(accuracy)}m gaps=$gapCount maxGap=${one(maxGapS)}s"
            )
        }
        if (now - lastNotificationAt >= 5000L) {
            lastNotificationAt = now
            updateNotification()
        }
    }

    private fun one(value: Double): String = String.format(Locale.US, "%.1f", value)

    private fun two(value: Double): String = String.format(Locale.US, "%.2f", value)

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive && listening) {
                val elapsed = ((System.currentTimeMillis() - startTime) / 1000L).coerceAtLeast(0L)
                RecordingState.elapsedS.value = elapsed
                delay(1000L)
            }
        }
    }

    private fun stopRecording() {
        if (stopping) return
        stopping = true
        listening = false
        tickerJob?.cancel()
        removeLocationUpdates()
        releaseWakeLock()
        unregisterScreenReceiver()

        val elapsedS = ((System.currentTimeMillis() - startTime) / 1000L).coerceAtLeast(0L)
        DiagLog.log(
            "ride",
            "stop id=$rideId elapsed=${elapsedS}s fixes=$sampleTotal rejected=$rejectedFixes " +
                "dist=${two(distanceM / 1000.0)}km gaps=$gapCount maxGap=${one(maxGapS)}s " +
                "battery=${batteryPercent()}%"
        )

        val id = rideId
        scope.launch {
            if (id > 0L) {
                runCatching { repository.finishRide(id, RideStatus.COMPLETED) }
                    .onFailure {
                        RecordingState.error.value = "数据分析失败：${it.message}"
                        DiagLog.log("analysis", "finish failed ride=$id: ${it.message}")
                    }
                RecordingState.finish(id)
            }
            ServiceCompat.stopForeground(this@RideService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun removeLocationUpdates() {
        try {
            locationManager.removeUpdates(listener)
        } catch (_: SecurityException) {
            // Permission can be revoked while a ride is running; nothing else to do.
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val powerManager = getSystemService(PowerManager::class.java)
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "EbikeTracker:RideRecording"
        ).apply {
            setReferenceCounted(false)
            acquire(3 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "骑行记录",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "记录骑行时显示的常驻通知"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): android.app.Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, RideService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_record)
            .setContentTitle("正在记录骑行")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, "结束", stopIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification() {
        val text = String.format(
            Locale.CHINA,
            "%.2f km · %.0f km/h",
            distanceM / 1000.0,
            RecordingState.speedMps.value * 3.6
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    override fun onDestroy() {
        listening = false
        tickerJob?.cancel()
        removeLocationUpdates()
        releaseWakeLock()
        unregisterScreenReceiver()
        if (!stopping && rideId > 0L) {
            val id = rideId
            DiagLog.log(
                "ride",
                "service destroyed while recording id=$id fixes=$sampleTotal " +
                    "dist=${two(distanceM / 1000.0)}km gaps=$gapCount -> marking interrupted"
            )
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { repository.finishRide(id, RideStatus.INTERRUPTED) }
            }
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ride_recording"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_START = "com.ebike.tracker.action.START"
        private const val ACTION_STOP = "com.ebike.tracker.action.STOP"
        private const val EXTRA_RIDE_ID = "ride_id"

        fun start(context: Context, rideId: Long) {
            val intent = Intent(context, RideService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RIDE_ID, rideId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, RideService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}
