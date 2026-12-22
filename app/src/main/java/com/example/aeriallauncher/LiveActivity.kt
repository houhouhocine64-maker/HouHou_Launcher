package com.example.aeriallauncher

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** قنوات M3U: الوقوف على قناة يشغّلها في النافذة، وبعد 3 ثوانٍ تملأ الشاشة. */
class LiveActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var list: ListView
    private lateinit var view: PlayerView
    private var player: ExoPlayer? = null
    private var channels: List<Pair<String, String>> = emptyList()
    private var full = false
    private var current = -1
    private val prefs by lazy { getSharedPreferences("launcher", MODE_PRIVATE) }

    private val play = Runnable {
        val i = list.selectedItemPosition - 1
        val c = channels.getOrNull(i)
        if (c != null && i != current) {
            current = i
            player?.setMediaItem(MediaItem.fromUri(c.second))
            player?.prepare()
            player?.playWhenReady = true
        }
    }
    private val expand = Runnable { if (current >= 0 && current == list.selectedItemPosition - 1) setFull(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = ListView(this)
        view = PlayerView(this)
        view.useController = false
        view.isFocusable = false
        view.keepScreenOn = true
        val root = LinearLayout(this)
        root.setBackgroundColor(Color.rgb(12, 14, 20))
        root.addView(list, LinearLayout.LayoutParams(0, -1, 2f))
        root.addView(view, LinearLayout.LayoutParams(0, -1, 3f))
        setContentView(root)
        list.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                h.removeCallbacksAndMessages(null)
                h.postDelayed(play, 600)
                h.postDelayed(expand, 3600)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        list.setOnItemClickListener { _, _, pos, _ ->
            if (pos == 0) askUrl() else { h.removeCallbacksAndMessages(null); play.run(); setFull(true) }
        }
    }

    override fun onStart() {
        super.onStart()
        val p = ExoPlayer.Builder(this).build()
        player = p
        view.player = p
        current = -1
        show()
        if ((prefs.getString("m3u", "") ?: "").isEmpty()) askUrl() else load()
    }

    override fun onStop() {
        super.onStop()
        h.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }

    private fun load() {
        val url = prefs.getString("m3u", "") ?: ""
        Thread {
            val out = ArrayList<Pair<String, String>>()
            try {
                var name = ""
                java.net.URL(url).openStream().bufferedReader().useLines { lines ->
                    for (raw in lines.take(20000)) {
                        val t = raw.trim()
                        if (t.startsWith("#EXTINF")) name = t.substringAfterLast(',')
                        else if (t.isNotEmpty() && !t.startsWith("#")) { out.add(name.ifEmpty { t } to t); name = "" }
                    }
                }
            } catch (_: Exception) { }
            runOnUiThread {
                channels = out
                show()
                if (out.isEmpty()) Toast.makeText(this, "M3U ✕", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun show() {
        val names = listOf("⚙  M3U") + channels.map { it.first }
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
        list.requestFocus()
    }

    private fun askUrl() {
        val e = EditText(this)
        e.setSingleLine()
        e.setText(prefs.getString("m3u", ""))
        AlertDialog.Builder(this).setTitle("M3U URL").setView(e)
            .setPositiveButton("OK") { _, _ ->
                prefs.edit().putString("m3u", e.text.toString().trim()).apply()
                current = -1
                load()
            }.setNegativeButton("✕", null).show()
    }

    private fun setFull(on: Boolean) {
        full = on
        list.visibility = if (on) View.GONE else View.VISIBLE
        window.decorView.systemUiVisibility = if (on) View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
        if (!on) list.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        if (full && k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (k == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                h.removeCallbacksAndMessages(null)
                setFull(false)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
