package com.ebike.tracker.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

fun formatDistance(meters: Double): String {
    return if (meters < 1000.0) {
        "${meters.roundToInt()} m"
    } else {
        String.format(Locale.CHINA, "%.2f km", meters / 1000.0)
    }
}

fun formatDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val secs = safe % 60
    return when {
        hours > 0 -> String.format(Locale.CHINA, "%d:%02d:%02d", hours, minutes, secs)
        else -> String.format(Locale.CHINA, "%d:%02d", minutes, secs)
    }
}

fun formatSpeedKmh(metersPerSecond: Double): String {
    return String.format(Locale.CHINA, "%.1f", metersPerSecond * 3.6)
}

fun formatDate(timestamp: Long): String {
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(timestamp))
}

fun directionLabel(direction: Int): String = if (direction > 0) "右弯" else "左弯"
