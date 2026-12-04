package com.copyroute.app.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.copyroute.app.R
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Foreground service keeping route recording and virtual location playback alive in the background.
 *
 * Uses a version-safe `startForeground` wrapper that passes
 * [ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION] on API 29+ with a fallback to the 2-argument
 * `startForeground` for HarmonyOS 卓易通 container compatibility.
 */
class LocationForegroundService : Service() {

    enum class Mode {
        RECORDING,
        PLAYBACK
    }

    enum class UserAction {
        PAUSE_OR_RESUME,
        STOP
    }

    fun interface ActionListener {
        fun onServiceAction(mode: Mode, action: UserAction)
    }

    private var currentMode: Mode = Mode.PLAYBACK

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val action = intent?.action ?: ACTION_UPDATE_STATUS

        when (action) {
            ACTION_STOP_SERVICE -> {
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_NOTIFY_PAUSE_RESUME -> {
                val mode = parseMode(intent?.getStringExtra(EXTRA_MODE))
                listeners.forEach { it.onServiceAction(mode, UserAction.PAUSE_OR_RESUME) }
                return START_STICKY
            }

            ACTION_NOTIFY_STOP -> {
                val mode = parseMode(intent?.getStringExtra(EXTRA_MODE))
                listeners.forEach { it.onServiceAction(mode, UserAction.STOP) }
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_RECORDING,
            ACTION_START_PLAYBACK,
            ACTION_UPDATE_STATUS -> {
                val mode = when (action) {
                    ACTION_START_RECORDING -> Mode.RECORDING
                    ACTION_START_PLAYBACK -> Mode.PLAYBACK
                    else -> parseMode(intent?.getStringExtra(EXTRA_MODE))
                }
                currentMode = mode
                val title = intent?.getStringExtra(EXTRA_TITLE)
                    ?: defaultTitle(mode)
                val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE)
                    ?: getString(R.string.notification_channel_description)
                val isPaused = intent?.getBooleanExtra(EXTRA_IS_PAUSED, false) ?: false

                val notification = buildNotification(
                    mode = mode,
                    title = title,
                    subtitle = subtitle,
                    isPaused = isPaused
                )
                startForegroundCompat(notification)
                return START_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.notification_channel_description)
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(
        mode: Mode,
        title: String,
        subtitle: String,
        isPaused: Boolean
    ): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val pauseResumeIntent = Intent(this, LocationForegroundService::class.java).apply {
            action = ACTION_NOTIFY_PAUSE_RESUME
            putExtra(EXTRA_MODE, mode.name)
        }
        val pauseResumePending = PendingIntent.getService(
            this,
            REQ_PAUSE_RESUME,
            pauseResumeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LocationForegroundService::class.java).apply {
            action = ACTION_NOTIFY_STOP
            putExtra(EXTRA_MODE, mode.name)
        }
        val stopPending = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseLabel = if (isPaused) "继续" else "暂停"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .apply {
                if (contentPendingIntent != null) {
                    setContentIntent(contentPendingIntent)
                }
            }
            .addAction(0, pauseLabel, pauseResumePending)
            .addAction(0, "停止", stopPending)
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
                return
            } catch (_: Throwable) {
                // Fallback for HarmonyOS 卓易通 container or OEM foreground type restrictions
            }
        }
        try {
            startForeground(NOTIFICATION_ID, notification)
        } catch (_: Throwable) {
            // Avoid crashing if background FGS start is restricted
        }
    }

    private fun stopForegroundCompat() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
            // Ignore in restricted/container environments
        }
    }

    private fun parseMode(raw: String?): Mode {
        return when (raw) {
            Mode.RECORDING.name -> Mode.RECORDING
            else -> Mode.PLAYBACK
        }
    }

    private fun defaultTitle(mode: Mode): String = when (mode) {
        Mode.RECORDING -> "CopyRoute 正在录制路线"
        Mode.PLAYBACK -> "CopyRoute 虚拟定位运行中"
    }

    companion object {
        const val CHANNEL_ID = "copyroute_virtual_location"
        const val NOTIFICATION_ID = 1042

        const val ACTION_START_RECORDING = "com.copyroute.app.action.START_RECORDING"
        const val ACTION_START_PLAYBACK = "com.copyroute.app.action.START_PLAYBACK"
        const val ACTION_UPDATE_STATUS = "com.copyroute.app.action.UPDATE_STATUS"
        const val ACTION_STOP_SERVICE = "com.copyroute.app.action.STOP_SERVICE"
        const val ACTION_NOTIFY_PAUSE_RESUME = "com.copyroute.app.action.NOTIFY_PAUSE_RESUME"
        const val ACTION_NOTIFY_STOP = "com.copyroute.app.action.NOTIFY_STOP"

        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"
        const val EXTRA_IS_PAUSED = "extra_is_paused"

        private const val REQ_PAUSE_RESUME = 201
        private const val REQ_STOP = 202

        private val listeners = CopyOnWriteArraySet<ActionListener>()

        fun addActionListener(listener: ActionListener) {
            listeners.add(listener)
        }

        fun removeActionListener(listener: ActionListener) {
            listeners.remove(listener)
        }

        fun startOrUpdate(
            context: Context,
            mode: Mode,
            title: String,
            subtitle: String,
            isPaused: Boolean = false
        ) {
            val intent = Intent(context, LocationForegroundService::class.java).apply {
                action = when (mode) {
                    Mode.RECORDING -> ACTION_START_RECORDING
                    Mode.PLAYBACK -> ACTION_START_PLAYBACK
                }
                putExtra(EXTRA_MODE, mode.name)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
                putExtra(EXTRA_IS_PAUSED, isPaused)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Throwable) {
                try {
                    context.startService(intent)
                } catch (_: Throwable) {
                    // Ignore when running in restricted background state
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationForegroundService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            try {
                context.stopService(intent)
            } catch (_: Throwable) {
                // Ignore if service was not running
            }
        }
    }
}
