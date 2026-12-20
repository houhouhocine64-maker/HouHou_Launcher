package com.example.aeriallauncher

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * حساب مواقيت الصلاة محلياً (بدون إنترنت) بطريقة رابطة العالم الإسلامي (MWL):
 * الفجر 18° والعشاء 17° والعصر بالمذهب الجمهور (الظل = 1).
 * الخوارزمية هي نفسها المستخدمة في praytimes.org.
 */
object PrayerTimes {
    private const val FAJR_ANGLE = 18.0
    private const val ISHA_ANGLE = 17.0
    private const val RISE_SET = 0.833

    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    private fun fix(a: Double, b: Double): Double = a - b * floor(a / b)
    private fun fixAngle(a: Double) = fix(a, 360.0)
    private fun fixHour(a: Double) = fix(a, 24.0)

    private fun julian(y0: Int, m0: Int, d: Int): Double {
        var y = y0
        var m = m0
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + d + b - 1524.5
    }

    // يعيد [ميل الشمس، معادلة الزمن]
    private fun sunPos(jd: Double): DoubleArray {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * sin(rad(g)) + 0.020 * sin(rad(2 * g)))
        val e = 23.439 - 0.00000036 * d
        val ra = fixHour(deg(atan2(cos(rad(e)) * sin(rad(l)), cos(rad(l)))) / 15.0)
        val eqt = q / 15.0 - ra
        val decl = deg(asin(sin(rad(e)) * sin(rad(l))))
        return doubleArrayOf(decl, eqt)
    }

    /** الأوقات بالساعات (توقيت المدينة): [فجر، شروق، ظهر، عصر، مغرب، عشاء] */
    fun hours(y: Int, m: Int, d: Int, lat: Double, lon: Double, tz: Double): DoubleArray {
        val jd = julian(y, m, d) - lon / (15.0 * 24.0)

        fun midDay(t: Double): Double = fixHour(12 - sunPos(jd + t)[1])

        fun angleTime(angle: Double, t: Double, ccw: Boolean): Double {
            val decl = sunPos(jd + t)[0]
            val noon = midDay(t)
            val x = (-sin(rad(angle)) - sin(rad(decl)) * sin(rad(lat))) /
                (cos(rad(decl)) * cos(rad(lat)))
            val h = deg(acos(x.coerceIn(-1.0, 1.0))) / 15.0
            return noon + if (ccw) -h else h
        }

        fun asrTime(factor: Double, t: Double): Double {
            val decl = sunPos(jd + t)[0]
            val angle = -deg(atan(1.0 / (factor + tan(rad(abs(lat - decl))))))
            return angleTime(angle, t, false)
        }

        var fajr = 5.0; var sunrise = 6.0; var dhuhr = 12.0
        var asr = 13.0; var maghrib = 18.0; var isha = 18.0
        repeat(2) {
            fajr = angleTime(FAJR_ANGLE, fajr / 24, true)
            sunrise = angleTime(RISE_SET, sunrise / 24, true)
            dhuhr = midDay(dhuhr / 24)
            asr = asrTime(1.0, asr / 24)
            maghrib = angleTime(RISE_SET, maghrib / 24, false)
            isha = angleTime(ISHA_ANGLE, isha / 24, false)
        }
        val shift = tz - lon / 15.0
        return doubleArrayOf(fajr, sunrise, dhuhr, asr, maghrib, isha).map { it + shift }.toDoubleArray()
    }

    /**
     * أوقات يوم معيّن (بعد [dayOffset] أيام من اليوم) بالمللي ثانية:
     * [فجر، شروق، ظهر، عصر، مغرب، عشاء] حسب المنطقة الزمنية للمدينة.
     */
    fun millis(lat: Double, lon: Double, tzId: String, dayOffset: Int): LongArray {
        val zone = TimeZone.getTimeZone(tzId)
        val cal = Calendar.getInstance(zone)
        cal.add(Calendar.DAY_OF_YEAR, dayOffset)
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val midnight = cal.timeInMillis
        val tz = zone.getOffset(midnight + 12 * 3600_000L) / 3600_000.0
        return hours(y, m, d, lat, lon, tz).map { h ->
            midnight + Math.round(h * 60.0) * 60_000L
        }.toLongArray()
    }
}
