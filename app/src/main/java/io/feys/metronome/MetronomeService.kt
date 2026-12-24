package io.feys.metronome

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.ServiceCompat

class MetronomeService : Service() {

    private lateinit var store: MetronomeStore
    private lateinit var overlayManager: FloatingOverlayManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifSummary: String = ""
    private var noisyReceiverRegistered = false

    private val noisyAudioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (MetronomeController.currentState(this@MetronomeService).isPlaying) {
                    MetronomeController.stop(this@MetronomeService, resetTimer = false)
                    Toast.makeText(this@MetronomeService, "音频输出断开，已自动暂停", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val stateListener: (MetronomeState) -> Unit = { st ->
        overlayManager.renderState(st)
        updateWakeLock(st.isPlaying)
        updateNotificationIfChanged(st)
        maybeStopIfIdle(st)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        MetronomeController.ensureInitialized(this)
        store = MetronomeController.getStore(this)
        overlayManager = FloatingOverlayManager(this, store) { performExitApp() }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FeysMetronome::AudioLock").apply {
            setReferenceCounted(false)
        }

        startForegroundCompat(buildNotification(MetronomeController.currentState(this)))
        registerNoisyReceiver()
        syncOverlayVisibility()
        MetronomeController.addListener(this, stateListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PLAY -> MetronomeController.togglePlay(this)
            ACTION_STOP_ALL -> {
                performExitApp()
                return START_NOT_STICKY
            }
            ACTION_SYNC_OVERLAY -> syncOverlayVisibility()
            ACTION_STATE_CHANGED -> {
                val st = MetronomeController.currentState(this)
                updateWakeLock(st.isPlaying)
                updateNotificationIfChanged(st)
                maybeStopIfIdle(st)
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlayManager.onConfigurationChanged()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterNoisyReceiver()
        MetronomeController.removeListener(stateListener)
        overlayManager.hide()
        updateWakeLock(false)
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        try {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(noisyAudioReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(noisyAudioReceiver, filter)
            }
            noisyReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        try {
            unregisterReceiver(noisyAudioReceiver)
        } catch (_: Exception) {
        }
        noisyReceiverRegistered = false
    }

    private fun performExitApp() {
        MetronomeController.stopForExit(this)
        overlayManager.hide()
        updateWakeLock(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        MetronomeController.notifyAppExit()
        stopSelf()
    }

    private fun syncOverlayVisibility() {
        if (store.isOverlayEnabled() && Settings.canDrawOverlays(this)) {
            overlayManager.show()
        } else {
            overlayManager.hide()
            maybeStopIfIdle(MetronomeController.currentState(this))
        }
    }

    private fun maybeStopIfIdle(st: MetronomeState) {
        val wantOverlay = store.isOverlayEnabled() && Settings.canDrawOverlays(this)
        if (!st.isPlaying && !wantOverlay) {
            stopSelf()
        }
    }

    private fun updateWakeLock(playing: Boolean) {
        val wl = wakeLock ?: return
        try {
            if (playing && !wl.isHeld) {
                wl.acquire(2 * 60 * 60 * 1000L) // max 2h safety cap
            } else if (!playing && wl.isHeld) {
                wl.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun startForegroundCompat(notif: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotificationIfChanged(state: MetronomeState) {
        val summary = formatNotifText(state)
        if (summary == lastNotifSummary) return
        lastNotifSummary = summary
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(state))
    }

    private fun formatNotifText(state: MetronomeState): String {
        val status = if (state.isPlaying) "播放中" else "已暂停"
        val timerPart = if (state.timerDurationSec > 0) " · 剩余 ${formatCountdown(state.timerRemainingSec)}" else ""
        return "${state.bpm} BPM · ${state.meterLabel} (${state.subdivision.label}) · $status$timerPart"
    }

    private fun buildNotification(state: MetronomeState): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Feys 节拍器",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }

        val openPi = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val togglePi = PendingIntent.getService(
            this,
            11,
            Intent(this, MetronomeService::class.java).setAction(ACTION_TOGGLE_PLAY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopAllPi = PendingIntent.getService(
            this,
            12,
            Intent(this, MetronomeService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleLabel = if (state.isPlaying) "暂停" else "播放"
        val text = formatNotifText(state)
        lastNotifSummary = text

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_metronome)
            .setContentTitle("feys-metronome")
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, toggleLabel, togglePi).build())
            .addAction(Notification.Action.Builder(null, "关闭", stopAllPi).build())
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "feys_metronome_service"
        private const val NOTIF_ID = 2001

        private const val ACTION_TOGGLE_PLAY = "io.feys.metronome.ACTION_TOGGLE_PLAY"
        private const val ACTION_STOP_ALL = "io.feys.metronome.ACTION_STOP_ALL"
        private const val ACTION_SYNC_OVERLAY = "io.feys.metronome.ACTION_SYNC_OVERLAY"
        private const val ACTION_STATE_CHANGED = "io.feys.metronome.ACTION_STATE_CHANGED"

        fun ensureRunning(context: Context) {
            val intent = Intent(context, MetronomeService::class.java).setAction(ACTION_SYNC_OVERLAY)
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) {
            }
        }

        fun syncOverlay(context: Context) {
            val store = MetronomeController.getStore(context)
            val playing = MetronomeController.currentState(context).isPlaying
            val wantOverlay = store.isOverlayEnabled() && Settings.canDrawOverlays(context)
            if (wantOverlay || playing) {
                ensureRunning(context)
            } else {
                context.stopService(Intent(context, MetronomeService::class.java))
            }
        }

        fun notifyStateChanged(context: Context) {
            val store = MetronomeController.getStore(context)
            val playing = MetronomeController.currentState(context).isPlaying
            val wantOverlay = store.isOverlayEnabled() && Settings.canDrawOverlays(context)
            if (!playing && !wantOverlay) {
                context.stopService(Intent(context, MetronomeService::class.java))
                return
            }
            val intent = Intent(context, MetronomeService::class.java).setAction(ACTION_STATE_CHANGED)
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
