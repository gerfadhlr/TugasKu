package com.ma.tugasku

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class MyFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "Refreshed FCM Token: $token")
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        Log.d(TAG, "Message received from: ${remoteMessage.from}")

        // Notification payload (aplikasi di depan)
        remoteMessage.notification?.let { n ->
            sendNotification(
                n.title ?: "Pengingat TugasKu",
                n.body ?: "Ada tugas yang perlu dikerjakan"
            )
        }

        // Data payload
        if (remoteMessage.notification == null && remoteMessage.data.isNotEmpty()) {
            sendNotification(
                remoteMessage.data["title"] ?: "Pengingat TugasKu",
                remoteMessage.data["body"] ?: "Ada tugas yang perlu dikerjakan"
            )
        }
    }

    private fun sendNotification(title: String, messageBody: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(messageBody)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pengingat TugasKu",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Notifikasi pengingat tugas kuliah" }
            manager.createNotificationChannel(channel)
        }
        manager.notify(System.currentTimeMillis().toInt(), builder.build())
    }

    companion object {
        private const val TAG = "MyFCMService"
        // Harus sama dengan default_notification_channel_id di AndroidManifest.xml
        private const val CHANNEL_ID = "tugasku_default_channel"
    }
}
