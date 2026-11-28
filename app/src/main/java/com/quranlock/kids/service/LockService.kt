package com.quranlock.kids.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.quranlock.kids.MainActivity
import com.quranlock.kids.data.QuranRepository

class LockService : Service() {

    private lateinit var repository: QuranRepository

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!repository.isTodayUnlocked()) {
                launchLockScreen(context)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = QuranRepository(this)
        startForegroundNotification()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!repository.isTodayUnlocked()) {
            launchLockScreen(this)
        }
        return START_STICKY
    }

    private fun launchLockScreen(context: Context) {
        val lockIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(lockIntent)
    }

    private fun startForegroundNotification() {
        val channelId = "quran_lock_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "حماية قفل القرآن",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("قفل القرآن مفعل")
            .setContentText("ورد اليوم: 10 آيات من جزء عمّ")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .build()
        startForeground(101, notification)
    }

    override fun onDestroy() {
        unregisterReceiver(screenReceiver)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
