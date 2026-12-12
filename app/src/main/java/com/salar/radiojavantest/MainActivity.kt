package com.salar.radiojavantest

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class MainActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var status: TextView
    private val streamUrl = "https://rjtvhls.wns.live/hls/stream.m3u8"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(15, 18, 28)
        window.navigationBarColor = Color.rgb(15, 18, 28)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 40, 24, 24)
            setBackgroundColor(Color.rgb(15, 18, 28))
        }
        val title = TextView(this).apply {
            text = "آزمایش پخش رادیو جوان"
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "آمادهٔ آزمایش"
            textSize = 16f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
        }
        val playerView = PlayerView(this).apply {
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        }
        val button = TextView(this).apply {
            text = "▶   شروع پخش"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(24, 18, 24, 18)
            setBackgroundColor(Color.rgb(35, 105, 150))
            setOnClickListener { startPlayback() }
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        root.addView(playerView, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(button, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        player = ExoPlayer.Builder(this).build().also { p ->
            playerView.player = p
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    status.text = when (playbackState) {
                        Player.STATE_BUFFERING -> "در حال اتصال و دریافت جریان..."
                        Player.STATE_READY -> "جریان دریافت شد؛ پخش را بررسی کنید."
                        Player.STATE_ENDED -> "پخش پایان یافت."
                        else -> status.text
                    }
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    status.text = "خطای پخش: ${error.errorCodeName}"
                }
            })
        }
    }

    private fun startPlayback() {
        status.text = "در حال اتصال..."
        val item = MediaItem.Builder().setUri(streamUrl).build()
        player?.setMediaItem(item)
        player?.prepare()
        player?.play()
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
