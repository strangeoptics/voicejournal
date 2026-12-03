package com.example.voicejournal.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import com.example.voicejournal.QuickRecordActivity
import com.example.voicejournal.R

object NotificationHelper {
    const val NOTIFICATION_ACTION = "com.example.voicejournal.NOTIFICATION_ACTION"
    private const val CHANNEL_ID = "voice_journal_channel"
    private const val NOTIFICATION_ID = 1

    fun showNotification(context: Context) {
        val intent = QuickRecordActivity.newIntent(context).apply {
            action = NOTIFICATION_ACTION
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Voice Journal",
            NotificationManager.IMPORTANCE_DEFAULT
        )
        notificationManager.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_quick_record_mic)
            .setContentTitle("Voice Journal")
            .setContentText("Ready to listen!")
            .setContentIntent(pendingIntent)
            .addAction(R.drawable.ic_quick_record_mic, "Start Listening", pendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
    }
}
