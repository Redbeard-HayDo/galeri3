package com.example.fotografduzenleyici.scan

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.fotografduzenleyici.MainActivity
import com.example.fotografduzenleyici.R

/** Galerideki taranmamış fotoğrafları arka planda tarar ve kişilere gruplar. */
class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private var foregroundOk = true

    override suspend fun doWork(): Result {
        // Ön plana alınamazsa (ör. uygulama arka plandayken otomatik başladıysa) sistem
        // sınırı içinde çalışmaya devam eder; ilerleme kaydolduğu için sonra sürdürülür.
        updateForeground(0, 0)
        return try {
            ScanRunner.run(
                applicationContext,
                onProgress = { done, total ->
                    setProgress(workDataOf(P_DONE to done, P_TOTAL to total))
                    if (done % 5 == 0 || done == total) updateForeground(done, total)
                },
                onClustering = { done, total ->
                    setProgress(workDataOf(P_DONE to done, P_TOTAL to total, P_CLUSTERING to true))
                },
            )
            Result.success()
        } catch (e: SecurityException) {
            // Galeri izni geri alınmış
            Log.w(TAG, "Galeri izni yok", e)
            Result.failure()
        }
    }

    private suspend fun updateForeground(done: Int, total: Int) {
        if (!foregroundOk) return
        try {
            setForeground(foregroundInfo(done, total))
        } catch (e: Exception) {
            foregroundOk = false
            Log.w(TAG, "Ön plan bildirimi başlatılamadı", e)
        }
    }

    private fun foregroundInfo(done: Int, total: Int): ForegroundInfo {
        val ctx = applicationContext
        val manager = ctx.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                ctx.getString(R.string.scan_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val openApp = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_scan)
            .setContentTitle(ctx.getString(R.string.scan_notification_title))
            .setContentText(
                if (total > 0) ctx.getString(R.string.scan_progress, done, total)
                else ctx.getString(R.string.scan_preparing)
            )
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val P_DONE = "done"
        const val P_TOTAL = "total"
        const val P_CLUSTERING = "clustering"
        private const val TAG = "ScanWorker"
        private const val CHANNEL_ID = "face_scan"
        private const val NOTIFICATION_ID = 1001
    }
}
