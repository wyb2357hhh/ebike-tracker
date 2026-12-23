package com.ebike.tracker

import android.app.Application
import androidx.room.Room
import com.amap.api.maps.MapsInitializer
import com.ebike.tracker.data.AppDatabase
import com.ebike.tracker.data.RideRepository
import com.ebike.tracker.diag.DiagLog
import com.ebike.tracker.diag.DeviceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class EbikeApp : Application() {
    lateinit var repository: RideRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        DiagLog.init(this)
        DiagLog.log("app", "process start pid=${android.os.Process.myPid()}")
        installCrashLogger()

        val database = Room.databaseBuilder(this, AppDatabase::class.java, "ebike.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()
        repository = RideRepository(database)

        if (BuildConfig.AMAP_KEY.isNotBlank()) {
            MapsInitializer.updatePrivacyShow(this, true, true)
            MapsInitializer.updatePrivacyAgree(this, true)
        }

        appScope.launch {
            runCatching { repository.recoverInterrupted() }
                .onFailure { DiagLog.log("app", "recoverInterrupted failed: ${it.message}") }
            runCatching { repository.backfillMetrics() }
                .onFailure { DiagLog.log("app", "backfillMetrics failed: ${it.message}") }
            DiagLog.log(
                "env",
                DeviceInfo.environmentSummary(this@EbikeApp).replace("\n", " | ")
            )
        }
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            DiagLog.log(
                "crash",
                "thread=${thread.name} ${throwable.javaClass.name}: ${throwable.message}\n" +
                    throwable.stackTraceToString()
            )
            previous?.uncaughtException(thread, throwable)
        }
    }
}
