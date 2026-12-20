package com.ironcoreapps.snapvault.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.ForegroundInfo
import com.ironcoreapps.snapvault.R

/**
 * Notification for the foreground service that keeps long shrinking/uploading alive.
 *
 * WorkManager's own `SystemForegroundService` is used through `setForeground()`; the `dataSync`
 * type must be declared both here and in the manifest (a typeless foreground service crashes on
 * targetSdk 34+). The channel is low-importance: visible, but silent.
 */
object UploadNotification {

    const val CHANNEL_ID = "snapvault-upload"
    private const val NOTIFICATION_ID = 4711

    /** Creates the channel on Android 8+; safe to call repeatedly. */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /** [percent] 0..100, or null for an indeterminate bar. */
    fun info(context: Context, title: String, text: String?, percent: Int? = null): ForegroundInfo {
        ensureChannel(context)
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply {
                if (text != null) setContentText(text)
                if (percent != null) setProgress(100, percent.coerceIn(0, 100), false) else setProgress(0, 0, true)
            }
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }
}
