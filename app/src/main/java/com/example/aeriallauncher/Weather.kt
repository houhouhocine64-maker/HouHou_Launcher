package com.example.aeriallauncher

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** الطقس والبحث عن المدينة عبر Open-Meteo (مجاني وبدون مفتاح). */
object Weather {

    class City(val name: String, val sub: String, val lat: Double, val lon: Double, val tz: String)

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        try {
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun search(q: String, lang: String): List<City> {
        val u = "https://geocoding-api.open-meteo.com/v1/search?name=" +
            URLEncoder.encode(q, "UTF-8") + "&count=6&format=json&language=" + lang
        val arr = JSONObject(get(u)).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<City>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val sub = listOf(o.optString("admin1"), o.optString("country"))
                .filter { it.isNotEmpty() }.joinToString("، ")
            out.add(
                City(
                    o.optString("name"), sub,
                    o.getDouble("latitude"), o.getDouble("longitude"),
                    o.optString("timezone", java.util.TimeZone.getDefault().id)
                )
            )
        }
        return out
    }

    /** (درجة الحرارة، رمز الطقس) */
    fun current(lat: Double, lon: Double): Pair<Double, Int>? {
        val u = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code&timezone=auto"
        val cur = JSONObject(get(u)).optJSONObject("current") ?: return null
        return Pair(cur.getDouble("temperature_2m"), cur.getInt("weather_code"))
    }

    fun emoji(code: Int): String = when (code) {
        0 -> "☀️"
        1, 2 -> "🌤️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67 -> "🌧️"
        in 71..77 -> "❄️"
        in 80..82 -> "🌧️"
        85, 86 -> "❄️"
        in 95..99 -> "⛈️"
        else -> "🌡️"
    }
}
