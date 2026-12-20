package com.example.aeriallauncher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File

/** جدولة تنبيه الأذان/التكبير عبر AlarmManager (يعمل حتى لو كان تطبيق آخر مفتوحاً). */
object PrayerScheduler {

    // مواضع الصلوات الخمس داخل مصفوفة PrayerTimes: فجر 0، ظهر 2، عصر 3، مغرب 4، عشاء 5
    private val IDX = intArrayOf(0, 2, 3, 4, 5)

    // [عربي، فرنسي، إنجليزي]
    val NAMES = arrayOf(
        arrayOf("الفجر", "Fajr", "Fajr"),
        arrayOf("الظهر", "Dhuhr", "Dhuhr"),
        arrayOf("العصر", "Asr", "Asr"),
        arrayOf("المغرب", "Maghrib", "Maghrib"),
        arrayOf("العشاء", "Isha", "Isha")
    )

    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun hasCity(c: Context): Boolean {
        val p = prefs(c)
        return p.getString("lat", null)?.toDoubleOrNull() != null &&
            p.getString("lon", null)?.toDoubleOrNull() != null
    }

    /** أوقات الصلوات الخمس (مللي ثانية) بعد [dayOffset] أيام، أو null إن لم تُحدَّد المدينة. */
    private fun day(c: Context, dayOffset: Int): LongArray? {
        val p = prefs(c)
        val lat = p.getString("lat", null)?.toDoubleOrNull() ?: return null
        val lon = p.getString("lon", null)?.toDoubleOrNull() ?: return null
        val tz = p.getString("tz", null) ?: java.util.TimeZone.getDefault().id
        val all = PrayerTimes.millis(lat, lon, tz, dayOffset)
        return LongArray(5) { all[IDX[it]] }
    }

    /** الصلاة القادمة: (رقم الصلاة 0..4، وقتها) بعد الآن + [minAheadMs]. */
    fun next(c: Context, minAheadMs: Long = 0L): Pair<Int, Long>? {
        val limit = System.currentTimeMillis() + minAheadMs
        for (off in 0..2) {
            val t = day(c, off) ?: return null
            for (i in 0 until 5) if (t[i] > limit) return Pair(i, t[i])
        }
        return null
    }

    fun name(prayer: Int, lang: Int): String = NAMES[prayer][lang]

    private fun pending(c: Context, prayer: Int): PendingIntent {
        val i = Intent(c, AdhanReceiver::class.java).putExtra("p", prayer)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        return PendingIntent.getBroadcast(c, 7001, i, flags)
    }

    fun cancel(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(c, 0))
    }

    fun schedule(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (prefs(c).getInt("adhan_on", 1) != 1) { cancel(c); return }
        val n = next(c, 60_000L) ?: run { cancel(c); return }
        val pi = pending(c, n.first)
        try {
            val exactOk = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            if (Build.VERSION.SDK_INT >= 23) {
                if (exactOk) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, n.second, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, n.second, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, n.second, pi)
            }
        } catch (_: Exception) {
            try { am.set(AlarmManager.RTC_WAKEUP, n.second, pi) } catch (_: Exception) { }
        }
    }
}

/** مجلدات ملفات الصوت: <تخزين>/Aerial/Adhan (ملفات adhan.mp3 و takbeer.mp3). */
fun adhanDirs(c: Context): List<File> {
    val ext = c.getExternalFilesDirs(null).filterNotNull()
    val appDirs = ext.map { File(it, "aerial/Adhan") }
    val rootDirs = ext.mapNotNull {
        val r = it.absolutePath.substringBefore("/Android/", "")
        if (r.isEmpty()) null else File(r, "Aerial/Adhan")
    }
    appDirs.forEach { it.mkdirs() }
    return appDirs + rootDirs
}

class AdhanReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val p = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
        if (p.getInt("adhan_on", 1) == 1) {
            val svc = Intent(c, AdhanService::class.java).putExtra("p", i.getIntExtra("p", 0))
            try {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(svc) else c.startService(svc)
            } catch (_: Exception) { }
        }
        PrayerScheduler.schedule(c)   // جدولة الصلاة التالية
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        PrayerScheduler.schedule(c)
    }
}
