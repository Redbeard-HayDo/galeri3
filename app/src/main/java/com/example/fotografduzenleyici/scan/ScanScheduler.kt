package com.example.fotografduzenleyici.scan

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object ScanScheduler {
    const val UNIQUE_SCAN = "face_scan"
    private const val UNIQUE_AUTO = "face_scan_auto"

    /** Taramayı hemen başlatır (zaten çalışıyorsa dokunmaz). */
    fun startNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_SCAN,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ScanWorker>().build(),
        )
    }

    fun cancelNow(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_SCAN)
    }

    /** Yeni çekilen fotoğrafları günde iki kez, yalnızca şarjdayken ve pil düşük değilken tarar. */
    fun setAuto(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (enabled) {
            wm.enqueueUniquePeriodicWork(
                UNIQUE_AUTO,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ScanWorker>(12, TimeUnit.HOURS)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiresCharging(true)
                            .setRequiresBatteryNotLow(true)
                            .build()
                    )
                    .build(),
            )
        } else {
            wm.cancelUniqueWork(UNIQUE_AUTO)
        }
    }
}
