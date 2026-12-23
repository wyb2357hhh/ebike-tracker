package com.ebike.tracker.location

import kotlinx.coroutines.flow.MutableStateFlow

object RecordingState {
    val isRecording = MutableStateFlow(false)
    val rideId = MutableStateFlow<Long?>(null)
    val startTime = MutableStateFlow(0L)
    val elapsedS = MutableStateFlow(0L)
    val distanceM = MutableStateFlow(0.0)
    val speedMps = MutableStateFlow(0.0)
    val sampleCount = MutableStateFlow(0)
    val finishedRideId = MutableStateFlow<Long?>(null)
    val error = MutableStateFlow<String?>(null)

    fun begin(id: Long, start: Long) {
        finishSignalConsumed()
        isRecording.value = true
        rideId.value = id
        startTime.value = start
        elapsedS.value = 0L
        distanceM.value = 0.0
        speedMps.value = 0.0
        sampleCount.value = 0
        error.value = null
    }

    fun update(elapsedSeconds: Long, distance: Double, speed: Double, samples: Int) {
        elapsedS.value = elapsedSeconds
        distanceM.value = distance
        speedMps.value = speed
        sampleCount.value = samples
    }

    fun finish(id: Long) {
        isRecording.value = false
        rideId.value = null
        speedMps.value = 0.0
        finishedRideId.value = id
    }

    fun finishSignalConsumed() {
        finishedRideId.value = null
    }

    fun reset() {
        isRecording.value = false
        rideId.value = null
        startTime.value = 0L
        elapsedS.value = 0L
        distanceM.value = 0.0
        speedMps.value = 0.0
        sampleCount.value = 0
        error.value = null
    }
}
