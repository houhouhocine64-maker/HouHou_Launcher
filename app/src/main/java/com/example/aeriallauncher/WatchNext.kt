package com.example.aeriallauncher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * محتوى "متابعة المشاهدة" من أربعة تطبيقات فقط: يوتيوب، سمارت تيوب، كلود ستريم، ستريميو.
 * المصدر: قاعدة بيانات أندرويد TV الرسمية (Watch Next + البرامج المنشورة)،
 * وتحتاج صلاحية READ_EPG_DATA؛ إن لم تُمنح يعيد قائمة فارغة دون أي خطأ.
 */
object WatchNext {

    class Item(
        val title: String,
        val poster: String?,
        val intent: Intent?,
        val pkg: String?,
        val progress: Int,
        val time: Long
    )

    // أجزاء من أسماء الحزم (تغطي النسخ المستقرة والتجريبية)
    private val ALLOWED = listOf(
        "com.google.android.youtube", "smarttube", "teamsmart", "liskovsoft",
        "cloudstream", "stremio"
    )

    private fun allowed(pkg: String?) = pkg != null && ALLOWED.any { pkg.lowercase().contains(it) }

    fun load(c: Context): List<Item> {
        if (Build.VERSION.SDK_INT < 26) return emptyList()
        val out = ArrayList<Item>()
        out.addAll(query(c, "content://android.media.tv/watch_next_program", false))
        out.addAll(query(c, "content://android.media.tv/preview_program", true))
        return out
            .distinctBy { (it.pkg ?: "") + "|" + it.title }
            .sortedByDescending { it.time }
            .take(12)
    }

    // [partialOnly] للبرامج المنشورة في القنوات: نأخذ فقط ما بدأت مشاهدته ولم يكتمل
    private fun query(c: Context, uri: String, partialOnly: Boolean): List<Item> {
        val out = ArrayList<Item>()
        try {
            val cur = c.contentResolver.query(Uri.parse(uri), null, null, null, null)
                ?: return emptyList()
            cur.use {
                fun col(n: String) = it.getColumnIndex(n)
                val iT = col("title"); val iP = col("poster_art_uri"); val iTh = col("thumbnail_uri")
                val iI = col("intent_uri"); val iPk = col("package_name")
                val iD = col("duration_millis"); val iPos = col("last_playback_position_millis")
                val iE = col("last_engagement_time_utc_millis")
                while (it.moveToNext()) {
                    val pkg = if (iPk >= 0) it.getString(iPk) else null
                    if (!allowed(pkg)) continue
                    val dur = if (iD >= 0) it.getLong(iD) else 0L
                    val pos = if (iPos >= 0) it.getLong(iPos) else 0L
                    val prog = if (dur > 0) (pos * 100 / dur).toInt().coerceIn(0, 100) else 0
                    if (prog >= 97) continue                    // مكتمل: لا يظهر
                    if (partialOnly && pos <= 0L) continue
                    val title = if (iT >= 0) it.getString(iT) ?: "" else ""
                    if (title.isEmpty()) continue
                    val poster = (if (iP >= 0) it.getString(iP) else null)
                        ?: (if (iTh >= 0) it.getString(iTh) else null)
                    val intent = try {
                        if (iI >= 0) it.getString(iI)?.let { s ->
                            Intent.parseUri(s, Intent.URI_INTENT_SCHEME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        } else null
                    } catch (_: Exception) { null }
                    val time = if (iE >= 0) it.getLong(iE) else 0L
                    out.add(Item(title, poster, intent, pkg, prog, time))
                }
            }
        } catch (_: Throwable) {
            return emptyList()
        }
        return out
    }
}
