package com.streamvault.feature.settings.adhan

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import com.streamvault.feature.settings.R

/** Every MediaPlayer operation, callback, timeout and release stays on the MAIN looper. */
class AdhanService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var focusGranted = false
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val timeout = Runnable { finishPlayback() }
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        // Never resume over another audio owner or after a phone call.
        if (change < 0) finishPlayback()
    }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        check(Looper.myLooper() == Looper.getMainLooper())
        val index = intent?.getIntExtra(AdhanScheduler.INDEX, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val scheduled = intent?.getLongExtra("scheduled_at", 0) ?: 0
        if (!AdhanPolicy.mayPlay(AdhanSettings.enabled(this), index) ||
            !AdhanSettings.notificationsAllowed(this) || scheduled <= 0 ||
            System.currentTimeMillis() - scheduled !in 0..300_000L) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!enterForeground()) { stopSelf(); return START_NOT_STICKY }
        val key = "$scheduled:$index"
        if (player != null || AdhanSettings.prefs(this).getString("last", null) == key) {
            if (player == null) finishPlayback()
            return START_NOT_STICKY
        }
        AdhanSettings.prefs(this).edit().putString("last", key).apply()
        try {
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            val result = if (Build.VERSION.SDK_INT >= 26) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes).setOnAudioFocusChangeListener(focusListener, main).build()
                focus = request
                audio.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
            focusGranted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!focusGranted) { finishPlayback(); return START_NOT_STICKY }
            val mp = MediaPlayer()
            player = mp
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setAudioAttributes(attributes)
            mp.setOnCompletionListener { finishPlayback() }
            mp.setOnErrorListener { _, _, _ -> finishPlayback(); true }
            mp.setOnPreparedListener {
                if (AdhanSettings.enabled(this)) it.start() else finishPlayback()
            }
            // openFd fails for compressed assets. Byte stream copying works with every packaging mode.
            val file = java.io.File.createTempFile("adhan-", ".mp3", cacheDir)
            try {
                assets.open(AdhanVoices.assetAt(AdhanSettings.voice(this))).use { source ->
                    file.outputStream().use { source.copyTo(it) }
                }
                java.io.FileInputStream(file).use { mp.setDataSource(it.fd) }
            } finally { file.delete() }
            mp.prepareAsync()
            main.postDelayed(timeout, 240_000L)
        } catch (_: Exception) { finishPlayback() }
        return START_NOT_STICKY
    }
    private fun enterForeground(): Boolean = try {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(
            "ap3_adhan", getString(R.string.adhan_title), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 7549, Intent(this, AdhanStopService::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "ap3_adhan")
            else @Suppress("DEPRECATION") Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(getString(R.string.adhan_title))
            .setContentText(getString(R.string.adhan_playing))
            .setCategory(Notification.CATEGORY_TRANSPORT).setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.adhan_stop), stop).build()).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7548, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(7548, notification)
        true
    } catch (_: Exception) { false }
    private fun finishPlayback() {
        check(Looper.myLooper() == Looper.getMainLooper())
        main.removeCallbacks(timeout)
        player?.release()
        player = null
        if (focusGranted) {
            if (Build.VERSION.SDK_INT >= 26) focus?.let { audio.abandonAudioFocusRequest(it) }
            else { @Suppress("DEPRECATION") audio.abandonAudioFocus(focusListener) }
        }
        focusGranted = false
        focus = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() { finishPlayback(); super.onDestroy() }
}

/** Notification button is an explicit user action; only stops, never starts audio. */
class AdhanStopService : Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        check(Looper.myLooper() == Looper.getMainLooper())
        stopService(Intent(this, AdhanService::class.java))
        stopSelf()
        return START_NOT_STICKY
    }
}
