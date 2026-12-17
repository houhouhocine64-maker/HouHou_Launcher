package com.example.aeriallauncher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.tvprovider.media.tv.TvContractCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

data class WatchNextItem(
    val title: String,
    val posterUrl: String?,
    val intentUri: String?,
    val packageName: String?
)

object WatchNextManager {

    @SuppressLint("RestrictedApi")
    fun loadWatchNext(context: Context, recyclerView: RecyclerView, enabled: Boolean) {
        if (!enabled) {
            recyclerView.visibility = View.GONE
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            val items = mutableListOf<WatchNextItem>()
            try {
                val cursor = context.contentResolver.query(
                    TvContractCompat.WatchNextPrograms.CONTENT_URI,
                    null, null, null, null
                )
                cursor?.use {
                    val titleIdx = it.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_TITLE)
                    val posterIdx = it.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_POSTER_ART_URI)
                    val intentIdx = it.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_INTENT_URI)
                    val pkgIdx = it.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_PACKAGE_NAME)

                    while (it.moveToNext()) {
                        val title = if (titleIdx >= 0) it.getString(titleIdx) ?: "" else ""
                        val poster = if (posterIdx >= 0) it.getString(posterIdx) else null
                        val intentUri = if (intentIdx >= 0) it.getString(intentIdx) else null
                        val pkg = if (pkgIdx >= 0) it.getString(pkgIdx) else null
                        if (intentUri != null || pkg != null) {
                            items.add(WatchNextItem(title, poster, intentUri, pkg))
                        }
                    }
                }
            } catch (_: Exception) {}

            withContext(Dispatchers.Main) {
                if (items.isEmpty()) {
                    recyclerView.visibility = View.GONE
                } else {
                    recyclerView.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
                    recyclerView.adapter = WatchNextAdapter(items)
                    recyclerView.visibility = View.VISIBLE
                }
            }
        }
    }

    private class WatchNextAdapter(private val items: List<WatchNextItem>) :
        RecyclerView.Adapter<WatchNextAdapter.VH>() {

        class VH(val card: FrameLayout, val img: ImageView, val label: TextView) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val card = FrameLayout(ctx).apply {
                layoutParams = ViewGroup.MarginLayoutParams(420, 236).apply { // نسبة 16:9 عريضة
                    marginEnd = 20
                }
                setBackgroundColor(Color.parseColor("#33FFFFFF"))
                isFocusable = true
                isClickable = true
                setOnFocusChangeListener { v, hasFocus ->
                    v.animate().scaleX(if (hasFocus) 1.08f else 1f).scaleY(if (hasFocus) 1.08f else 1f).setDuration(150).start()
                }
            }
            val img = ImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            val label = TextView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
                setBackgroundColor(Color.parseColor("#99000000"))
                setTextColor(Color.WHITE)
                textSize = 13f
                maxLines = 1
                setPadding(12, 6, 12, 6)
            }
            card.addView(img)
            card.addView(label)
            return VH(card, img, label)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.label.text = item.title

            if (!item.posterUrl.isNullOrEmpty()) {
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val stream = URL(item.posterUrl).openStream()
                        val bmp = BitmapFactory.decodeStream(stream)
                        withContext(Dispatchers.Main) { holder.img.setImageBitmap(bmp) }
                    } catch (_: Exception) {}
                }
            }

            holder.card.setOnClickListener {
                val ctx = it.context
                try {
                    if (!item.intentUri.isNullOrEmpty()) {
                        val intent = Intent.parseUri(item.intentUri, Intent.URI_INTENT_SCHEME)
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(intent)
                    } else if (!item.packageName.isNullOrEmpty()) {
                        ctx.packageManager.getLaunchIntentForPackage(item.packageName)?.let { ctx.startActivity(it) }
                    }
                } catch (_: Exception) {}
            }
        }
    }
}
