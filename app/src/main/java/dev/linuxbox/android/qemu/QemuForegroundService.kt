package dev.linuxbox.android.qemu

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder

class QemuForegroundService : Service() {
    companion object {
        const val CHANNEL_ID = "linuxbox_qemu_vm"
        const val NOTIFICATION_ID = 4201
    }

    inner class LocalBinder : Binder() {
        fun getService(): QemuForegroundService = this@QemuForegroundService
    }

    private val binder = LocalBinder()
    val processManager = QemuProcessManager()

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("LinuxBox Desktop VM")
            .setContentText("QEMU sandbox service active")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        processManager.stop()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LinuxBox QEMU VM",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }
}
