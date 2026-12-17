package com.example.aeriallauncher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

object WeatherAndPrayerManager {

    fun updateWeatherAndPrayers(context: Context, city: String, weatherView: TextView?) {
        if (city.isBlank()) {
            weatherView?.visibility = View.GONE
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val encodedCity = URLEncoder.encode(city.trim(), "UTF-8")
                // 1. جلب إحداثيات المدينة والطقس من Open-Meteo
                val geoUrl = "https://open-meteo.com"
                val geoJson = JSONObject(URL(geoUrl).readText())
                val results = geoJson.optJSONArray("results") ?: return@launch
                if (results.length() == 0) return@launch

                val loc = results.getJSONObject(0)
                val lat = loc.getDouble("latitude")
                val lon = loc.getDouble("longitude")

                val weatherUrl = "https://open-meteo.com"
                val wJson = JSONObject(URL(weatherUrl).readText()).getJSONObject("current_weather")
                val temp = wJson.getDouble("temperature").toInt()
                val code = wJson.getInt("weathercode")
                val icon = weatherEmoji(code)

                withContext(Dispatchers.Main) {
                    weatherView?.text = "$icon $temp°C"
                    weatherView?.visibility = View.VISIBLE
                }

                // 2. جلب مواقيت الصلاة حسب رابطة العالم الإسلامي (method=3)
                val prayerUrl = "https://aladhan.com"
                val pJson = JSONObject(URL(prayerUrl).readText())
                    .getJSONObject("data")
                    .getJSONObject("timings")

                scheduleAllPrayers(context, pJson)
            } catch (_: Exception) {
                // تجاهل أخطاء الشبكة بهدوء
            }
        }
    }

    private fun weatherEmoji(code: Int): String = when (code) {
        0 -> "☀️"
        1, 2, 3 -> "⛅"
        45, 48 -> "🌫️"
        51, 53, 55, 61, 63, 65 -> "🌧️"
        71, 73, 75 -> "❄️"
        95, 96, 99 -> "⛈️"
        else -> "🌤️"
    }

    private fun scheduleAllPrayers(context: Context, timings: JSONObject) {
        val prefs = context.getSharedPreferences("aerial_prefs", Context.MODE_PRIVATE)
        val mode = prefs.getString("adhan_mode", "takbir") ?: "takbir" // "off", "takbir", "adhan"
        if (mode == "off") return

        val prayers = listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = Calendar.getInstance()

        prayers.forEachIndexed { index, name ->
            val timeStr = timings.optString(name).substringBefore(" ") // "05:12"
            val parts = timeStr.split(":")
            if (parts.size == 2) {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, parts[0].toInt())
                    set(Calendar.MINUTE, parts[1].toInt())
                    set(Calendar.SECOND, 0)
                }
                if (cal.after(now)) {
                    val intent = Intent(context, AdhanReceiver::class.java).apply {
                        putExtra("prayer_name", name)
                        putExtra("mode", mode)
                    }
                    val pending = PendingIntent.getBroadcast(
                        context,
                        100 + index,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    try {
                        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pending)
                    } catch (_: Exception) {
                        alarmManager.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pending)
                    }
                }
            }
        }
    }
}

class AdhanReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val mode = intent.getStringExtra("mode") ?: "takbir"
        if (mode == "off") return

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        var focusRequest: AudioFocusRequest? = null

        // إيقاف أي تطبيق يعمل حالياً (YouTube / SmartTube / Stremio...) مؤقتاً
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            audioManager.requestAudioFocus(focusRequest)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }

        val musicDir = File(Environment.getExternalStorageDirectory(), "Aerial/Music")
        val targetFile = if (mode == "adhan") File(musicDir, "adhan.mp3") else File(musicDir, "takbir.mp3")

        val releaseAudio = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        }

        try {
            val mp = MediaPlayer().apply {
                if (targetFile.exists()) {
                    setDataSource(targetFile.absolutePath)
                } else {
                    val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    setDataSource(context, fallbackUri)
                }
                setOnCompletionListener {
                    it.release()
                    releaseAudio()
                }
                prepare()
                start()
            }
            // في حال اختيار "تكبير" فقط، نوقفه تلقائياً بعد 15 ثانية ليعود المشاهد لبرنامجه
            if (mode == "takbir") {
                Handler(Looper.getMainLooper()).postDelayed({
                    try {
                        if (mp.isPlaying) mp.stop()
                        mp.release()
                    } catch (_: Exception) {}
                    releaseAudio()
                }, 15000)
            }
        } catch (_: Exception) {
            releaseAudio()
        }
    }
}
