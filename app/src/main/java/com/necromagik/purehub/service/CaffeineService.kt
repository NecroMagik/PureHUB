package com.necromagik.purehub.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.*
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.necromagik.purehub.MainActivity
import com.necromagik.purehub.R
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class CaffeineService : Service() {

    companion object {
        private const val TAG = "PureHUB-Caffeine"
        private const val WAKELOCK_TAG = "PureHUB:CaffeineServiceWakeLock"
        private const val CHANNEL_ID = "purehub_caffeine_channel"
        private const val NOTIFICATION_ID = 103

        const val ACTION_START = "com.necromagik.purehub.ACTION_CAFFEINE_START"
        const val ACTION_STOP = "com.necromagik.purehub.ACTION_CAFFEINE_STOP"
        const val EXTRA_MINUTES = "extra_minutes"

        @Volatile
        var isRunning = false
            private set

        @Volatile
        var remainingSecondsTotal = 0
            private set

        @Volatile
        var currentMinutes = 0
            private set

        val isInfinite: Boolean
            get() = isRunning && currentMinutes == CaffeinePreferences.INFINITE_MINUTES

        private val tickListeners = CopyOnWriteArrayList<() -> Unit>()

        fun addTickListener(listener: () -> Unit) {
            tickListeners.add(listener)
        }

        fun removeTickListener(listener: () -> Unit) {
            tickListeners.remove(listener)
        }

        fun notifyTick() {
            for (listener in tickListeners) {
                try {
                    listener.invoke()
                } catch (_: Throwable) {}
            }
        }

        fun requestTileUpdate(context: Context) {
            try {
                TileService.requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, CaffeineTileService::class.java)
                )
            } catch (e: Throwable) {
                Log.e(TAG, "Ошибка requestListeningState: ${e.message}")
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var tickerTask: ScheduledFuture<*>? = null
    private var expireTask: ScheduledFuture<*>? = null
    private var notifyOnDestroy = true

    private val mainHandler = Handler(Looper.getMainLooper())

    // Как в LineageOS: если пользователь сам погасил экран кнопкой питания — Кофеин выключается
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                Log.i(TAG, "[Service] Экран погашен вручную — остановка Кофеина")
                notifyOnDestroy = false
                stopSelf()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                Log.i(TAG, "[Service] Ручная остановка службы")
                notifyOnDestroy = true
                stopSelf()
            }
            ACTION_START -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 3)
                startCaffeine(minutes)
            }
        }
        return START_NOT_STICKY
    }

    private fun startCaffeine(minutes: Int) {
        cancelScheduledTasks()
        notifyOnDestroy = true

        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (powerManager == null) {
            stopSelf()
            return
        }

        if (wakeLock == null) {
            @Suppress("DEPRECATION")
            wakeLock = powerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                WAKELOCK_TAG
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        isRunning = true
        currentMinutes = minutes

        if (minutes == CaffeinePreferences.INFINITE_MINUTES) {
            remainingSecondsTotal = -1
            startForeground(NOTIFICATION_ID, buildNotification("∞"))
            notifyTick()
            requestTileUpdate(this)
            return
        }

        remainingSecondsTotal = minutes * 60
        startForeground(NOTIFICATION_ID, buildNotification(formatRemainingTime()))
        notifyTick()
        requestTileUpdate(this)

        tickerTask = scheduler.scheduleAtFixedRate({
            if (remainingSecondsTotal > 0) {
                remainingSecondsTotal--
                mainHandler.post {
                    if (remainingSecondsTotal <= 60 || remainingSecondsTotal % 30 == 0) {
                        updateNotification()
                    }
                    notifyTick()
                }
            }
        }, 1, 1, TimeUnit.SECONDS)

        // По истечении X минут просто отпускаем WakeLock — дальше работает дефолтный тайм-аут системы
        expireTask = scheduler.schedule({
            mainHandler.post {
                Log.i(TAG, "[Service] Время Кофеина истекло, возврат к системному тайм-ауту")
                notifyOnDestroy = true
                stopSelf()
            }
        }, minutes * 60L, TimeUnit.SECONDS)
    }

    private fun releaseWakeLockInternal() {
        try {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (_: Exception) {}
        wakeLock = null
    }

    private fun cancelScheduledTasks() {
        tickerTask?.cancel(false)
        expireTask?.cancel(false)
        tickerTask = null
        expireTask = null
    }

    private fun formatRemainingTime(): String {
        if (currentMinutes == CaffeinePreferences.INFINITE_MINUTES) return "∞"
        return if (remainingSecondsTotal < 60) {
            "${remainingSecondsTotal}с"
        } else {
            "${(remainingSecondsTotal + 59) / 60}м"
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Режим Кофеин",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(timeRemaining: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            2,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, CaffeineService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            104,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val defaultTimeout = CaffeinePreferences.formatSystemTimeout(this)
        val contentText = if (currentMinutes == CaffeinePreferences.INFINITE_MINUTES) {
            "Экран удерживается постоянно (до блокировки)"
        } else {
            "После отключения экран погаснет через $defaultTimeout"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Кофеин активен: $timeRemaining")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_notification_coffee)
            .setColor(0xFF00E676.toInt())
            .setContentIntent(openAppPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_notification_coffee, "Выключить", stopPendingIntent)
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(formatRemainingTime()))
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(screenOffReceiver)
        } catch (_: Throwable) {}

        val wasRunning = isRunning
        cancelScheduledTasks()
        releaseWakeLockInternal()
        isRunning = false
        remainingSecondsTotal = 0
        currentMinutes = 0
        notifyTick()
        requestTileUpdate(this)

        if (wasRunning && notifyOnDestroy) {
            val defaultTimeout = CaffeinePreferences.formatSystemTimeout(applicationContext)
            mainHandler.post {
                Toast.makeText(
                    applicationContext,
                    "Кофеин выключен. Экран погаснет через $defaultTimeout",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        scheduler.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}