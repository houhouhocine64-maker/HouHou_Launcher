package com.example.aeriallauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.io.File

/**
 * يشغّل الأذان أو التكبير لبضع ثوان فوق أي تطبيق مفتوح.
 * يطلب "تركيز صوتي مؤقت" فتتوقف التطبيقات المتعاونة (يوتيوب، ستريميو...) مؤقتاً
 * ثم تستأنف تلقائياً عند انتهاء الصوت.
 */
class AdhanService : Service() {

    private var mp: MediaPlayer? = null
    private var am: AudioManager? = null
    private var focusReq: AudioFocusRequest? = null
    private val h = Handler(Looper.getMainLooper())
    private var finished = false

    private val audioExt = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = (intent?.getIntExtra("p", 0) ?: 0).coerceIn(0, 4)
        startFg(PrayerScheduler.NAMES[p][0] + " · " + PrayerScheduler.NAMES[p][2])
        play()
        return START_NOT_STICKY
    }

    private fun startFg(text: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val b: Notification.Builder = if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel("adhan", "Adhan", NotificationManager.IMPORTANCE_LOW)
                )
                Notification.Builder(this, "adhan")
            } else {
                @Suppress("DEPRECATION") Notification.Builder(this)
            }
            val n = b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("HouHou Launcher")
                .setContentText(text)
                .build()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(77, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(77, n)
            }
        } catch (_: Exception) { }
    }

    private fun prefs() = getSharedPreferences("launcher", Context.MODE_PRIVATE)

    private fun soundFile(): File? {
        val type = prefs().getInt("adhan_type", 0)
        val keys = if (type == 0) listOf("adhan", "azan", "athan", "adan")
        else listOf("takbeer", "takbir", "tkbir", "takbir")
        return adhanDirs(this)
            .flatMap { it.listFiles()?.toList() ?: emptyList() }
            .filter { it.isFile && it.extension.lowercase() in audioExt }
            .firstOrNull { f -> keys.any { f.nameWithoutExtension.lowercase().contains(it) } }
    }

    @Suppress("DEPRECATION")
    private fun requestFocus() {
        val a = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am = a
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        if (Build.VERSION.SDK_INT >= 26) {
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .build()
            focusReq = r
            a.requestAudioFocus(r)
        } else {
            a.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        }
    }

    private fun play() {
        try {
            requestFocus()
            val m = MediaPlayer()
            mp = m
            m.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            val f = soundFile()
            if (f != null) m.setDataSource(f.absolutePath)
            else m.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            val vol = prefs().getInt("adhan_vol", 80) / 100f
            m.setVolume(vol, vol)
            m.setOnCompletionListener { finish() }
            m.setOnErrorListener { _, _, _ -> finish(); true }
            m.setOnPreparedListener {
                it.start()
                val mx = prefs().getInt("adhan_max", 0)
                if (mx > 0) h.postDelayed({ finish() }, mx * 1000L)
            }
            m.prepareAsync()
        } catch (_: Exception) {
            finish()
        }
    }

    @Suppress("DEPRECATION")
    private fun finish() {
        if (finished) return
        finished = true
        h.removeCallbacksAndMessages(null)
        try { mp?.stop() } catch (_: Exception) { }
        mp?.release()
        mp = null
        try {
            if (Build.VERSION.SDK_INT >= 26) focusReq?.let { am?.abandonAudioFocusRequest(it) }
            else am?.abandonAudioFocus(null)
        } catch (_: Exception) { }
        try { stopForeground(true) } catch (_: Exception) { }
        stopSelf()
    }

    override fun onDestroy() {
        finish()
        super.onDestroy()
    }
}
