package com.manish.studioai

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.RangeSlider
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var slider: RangeSlider
    private lateinit var rangeText: TextView
    private lateinit var exportBtn: MaterialButton
    private lateinit var progress: ProgressBar
    private var videoUri: Uri? = null
    private val handler = Handler(Looper.getMainLooper())

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { loadVideo(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        slider = findViewById(R.id.trimSlider)
        rangeText = findViewById(R.id.rangeText)
        exportBtn = findViewById(R.id.exportBtn)
        progress = findViewById(R.id.progress)

        player = ExoPlayer.Builder(this).build()
        findViewById<PlayerView>(R.id.playerView).player = player

        findViewById<MaterialButton>(R.id.pickBtn).setOnClickListener { picker.launch("video/*") }
        exportBtn.setOnClickListener { exportVideo() }

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && !slider.isEnabled) {
                    val secs = (player.duration / 1000f).coerceAtLeast(1f)
                    slider.valueFrom = 0f; slider.valueTo = secs
                    slider.values = listOf(0f, secs)
                    slider.isEnabled = true; exportBtn.isEnabled = true
                    updateRangeText()
                }
            }
        })
        slider.addOnChangeListener { s, _, fromUser ->
            updateRangeText()
            if (fromUser) player.seekTo((s.values[0] * 1000).toLong())
        }
    }

    private fun loadVideo(uri: Uri) {
        videoUri = uri
        slider.isEnabled = false; exportBtn.isEnabled = false
        player.setMediaItem(MediaItem.fromUri(uri)); player.prepare(); player.play()
    }

    private fun updateRangeText() {
        val v = slider.values
        rangeText.text = "Trim: %.1fs – %.1fs (%.1fs)".format(v[0], v[1], v[1] - v[0])
    }

    private fun exportVideo() {
        val uri = videoUri ?: return
        val (start, end) = slider.values.map { (it * 1000).toLong() }
        val item = MediaItem.Builder().setUri(uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(start).setEndPositionMs(end).build()
            ).build()
        val out = File(cacheDir, "export_${System.currentTimeMillis()}.mp4")
        player.pause()
        exportBtn.isEnabled = false
        progress.visibility = View.VISIBLE; progress.progress = 0

        val transformer = Transformer.Builder(this)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) {
                    handler.removeCallbacksAndMessages(null)
                    saveToGallery(out)
                    progress.visibility = View.GONE; exportBtn.isEnabled = true
                }
                override fun onError(composition: Composition, result: ExportResult, e: ExportException) {
                    handler.removeCallbacksAndMessages(null)
                    progress.visibility = View.GONE; exportBtn.isEnabled = true
                    Toast.makeText(this@MainActivity, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }).build()
        transformer.start(EditedMediaItem.Builder(item).build(), out.absolutePath)

        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE)
                    progress.progress = holder.progress
                handler.postDelayed(this, 300)
            }
        })
    }

    private fun saveToGallery(file: File) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "ManishStudio_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29)
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ManishStudio")
        }
        val target = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (target == null) {
            Toast.makeText(this, "Could not save to gallery", Toast.LENGTH_LONG).show(); return
        }
        contentResolver.openOutputStream(target)?.use { o -> file.inputStream().use { it.copyTo(o) } }
        file.delete()
        Toast.makeText(this, "Saved to Movies/ManishStudio", Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); player.release(); super.onDestroy() }
}
