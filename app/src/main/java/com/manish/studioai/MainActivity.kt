package com.manish.studioai

import android.content.ContentValues
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.RangeSlider
import com.google.android.material.slider.Slider
import java.io.File

class MainActivity : AppCompatActivity() {

    private val BG = Color.parseColor("#0A0E14")
    private val SURFACE = Color.parseColor("#141B26")
    private val SURFACE2 = Color.parseColor("#1E2836")
    private val BLUE = Color.parseColor("#2F80ED")
    private val TEXT = Color.parseColor("#E6EDF3")
    private val MUTED = Color.parseColor("#8B98A8")
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    enum class Tool(val label: String) {
        EDIT("✂ Edit"), TRIM("⏱ Trim"), SPEED("⚡ Speed"), FILTER("🎨 Filters"),
        ADJUST("☀ Adjust"), TEXT("🔤 Text"), AUDIO("🎵 Audio"), CANVAS("▣ Canvas"), EXPORT("⬆ Export")
    }

    private lateinit var player: ExoPlayer
    private lateinit var musicPlayer: ExoPlayer
    private lateinit var timelineRow: LinearLayout
    private lateinit var infoText: TextView
    private lateinit var panel: LinearLayout
    private lateinit var toolRow: LinearLayout
    private lateinit var progress: ProgressBar
    private lateinit var undoBtn: MaterialButton
    private lateinit var redoBtn: MaterialButton
    private lateinit var exportBtn: MaterialButton

    private var state = EditorState()
    private val undoStack = ArrayDeque<EditorState>()
    private val redoStack = ArrayDeque<EditorState>()
    private var selected = 0
    private var tool = Tool.EDIT
    private var exporting = false
    private var previewEffectsFailed = false
    private var effectsApplied = false
    private var currentMusic: Uri? = null
    private val handler = Handler(Looper.getMainLooper())

    private val pickVideos = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) addClips(uris)
    }
    private val pickMusic = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val name = displayName(uri) ?: "Music track"
            update { it.copy(s = it.s.copy(musicUri = uri, musicName = name)) }
        }
    }

    // ---------------------------------------------------------------- setup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        player = ExoPlayer.Builder(this).build()
        musicPlayer = ExoPlayer.Builder(this).build()
        musicPlayer.repeatMode = Player.REPEAT_MODE_ONE

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.setPadding(dp(12), dp(8), dp(12), dp(8))

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.text = "Manish Studio AI"
        title.setTextColor(BLUE)
        title.textSize = 19f
        title.setTypeface(title.typeface, Typeface.BOLD)
        top.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        undoBtn = smallButton("↶", SURFACE2) { undo() }
        redoBtn = smallButton("↷", SURFACE2) { redo() }
        exportBtn = smallButton("Export", BLUE) { startExport() }
        top.addView(undoBtn, marginEnd(4))
        top.addView(redoBtn, marginEnd(4))
        top.addView(exportBtn)
        root.addView(top)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progress.max = 100
        progress.visibility = View.GONE
        root.addView(progress, LinearLayout.LayoutParams(MATCH, WRAP))

        val playerView = PlayerView(this)
        playerView.player = player
        playerView.setBackgroundColor(Color.BLACK)
        val pvLp = LinearLayout.LayoutParams(MATCH, 0, 1f)
        pvLp.topMargin = dp(6)
        root.addView(playerView, pvLp)

        infoText = label("Tap + to add videos", 12f)
        val infoLp = LinearLayout.LayoutParams(MATCH, WRAP)
        infoLp.topMargin = dp(6)
        root.addView(infoText, infoLp)

        val tlScroll = HorizontalScrollView(this)
        tlScroll.isHorizontalScrollBarEnabled = false
        timelineRow = LinearLayout(this)
        tlScroll.addView(timelineRow)
        val tlLp = LinearLayout.LayoutParams(MATCH, dp(60))
        tlLp.topMargin = dp(4)
        root.addView(tlScroll, tlLp)

        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(dp(12), dp(10), dp(12), dp(10))
        val panelScroll = ScrollView(this)
        panelScroll.setBackgroundColor(SURFACE)
        panelScroll.addView(panel)
        val psLp = LinearLayout.LayoutParams(MATCH, dp(215))
        psLp.topMargin = dp(8)
        root.addView(panelScroll, psLp)

        val toolScroll = HorizontalScrollView(this)
        toolScroll.isHorizontalScrollBarEnabled = false
        toolRow = LinearLayout(this)
        toolScroll.addView(toolRow)
        val tsLp = LinearLayout.LayoutParams(MATCH, WRAP)
        tsLp.topMargin = dp(6)
        root.addView(toolScroll, tsLp)

        setContentView(root)

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (state.clips.isNotEmpty()) {
                    selected = player.currentMediaItemIndex.coerceIn(0, state.clips.size - 1)
                    renderTimeline()
                    if (tool == Tool.TRIM || tool == Tool.EDIT) renderPanel()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (state.s.musicUri != null) musicPlayer.playWhenReady = isPlaying
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!previewEffectsFailed && effectsApplied) {
                    previewEffectsFailed = true
                    toast("Live effect preview isn't supported on this phone. Export will still apply them.")
                    rebuildPreview()
                } else {
                    toast("Preview error: ${error.errorCodeName}")
                }
            }
        })

        renderAll()
    }

    override fun onPause() {
        super.onPause()
        player.pause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player.release()
        musicPlayer.release()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- state / undo

    private fun update(f: (EditorState) -> EditorState) {
        val next = f(state)
        if (next == state) return
        undoStack.addLast(state)
        while (undoStack.size > 50) undoStack.removeFirst()
        redoStack.clear()
        applyState(next)
    }

    private fun applyState(next: EditorState) {
        val old = state
        state = next
        selected = selected.coerceIn(0, (next.clips.size - 1).coerceAtLeast(0))
        renderAll()
        if (previewKey(old) != previewKey(next)) rebuildPreview() else applyLiveSettings()
    }

    /** Only settings that change the picture need a full preview rebuild. */
    private fun previewKey(st: EditorState) = st.copy(
        s = st.s.copy(
            speed = 1f, originalVolume = 1f, musicVolume = 1f, muteOriginal = false,
            musicUri = null, musicName = "", resolution = 1080
        )
    )

    private fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(state)
        applyState(undoStack.removeLast())
    }

    private fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(state)
        applyState(redoStack.removeLast())
    }

    // ---------------------------------------------------------------- preview

    private fun rebuildPreview() {
        val clips = state.clips
        if (clips.isEmpty()) {
            player.stop()
            player.clearMediaItems()
            applyLiveSettings()
            return
        }
        val wasPlaying = player.playWhenReady
        val idx = player.currentMediaItemIndex
        val pos = player.currentPosition
        val i = selected.coerceIn(0, clips.size - 1)
        val startPos = if (idx == i) pos.coerceIn(0L, (clips[i].lengthMs - 100).coerceAtLeast(0L)) else 0L

        val effects: List<Effect> =
            if (previewEffectsFailed) emptyList() else EffectsFactory.videoEffects(state, forExport = false)
        if (effects.isNotEmpty() || effectsApplied) {
            try {
                player.setVideoEffects(effects)
                effectsApplied = effects.isNotEmpty()
            } catch (e: Exception) {
                previewEffectsFailed = true
            }
        }
        player.setMediaItems(clips.map { EffectsFactory.mediaItem(it) }, i, startPos)
        player.prepare()
        player.playWhenReady = wasPlaying
        applyLiveSettings()
    }

    private fun applyLiveSettings() {
        val s = state.s
        player.setPlaybackSpeed(s.speed)
        player.volume = if (s.muteOriginal) 0f else s.originalVolume
        val mu = s.musicUri
        if (mu == null) {
            if (currentMusic != null) {
                musicPlayer.stop()
                musicPlayer.clearMediaItems()
                currentMusic = null
            }
        } else {
            if (mu != currentMusic) {
                musicPlayer.setMediaItem(MediaItem.fromUri(mu))
                musicPlayer.prepare()
                currentMusic = mu
            }
            musicPlayer.volume = s.musicVolume
            musicPlayer.playWhenReady = player.isPlaying
        }
    }

    // ---------------------------------------------------------------- clips

    private fun addClips(uris: List<Uri>) {
        toast("Loading ${uris.size} video(s)…")
        Thread {
            val newClips = uris.mapNotNull { readClip(it) }
            runOnUiThread {
                if (newClips.isEmpty()) {
                    toast("Couldn't read those videos")
                } else {
                    val firstNew = state.clips.size
                    selected = firstNew
                    update { it.copy(clips = it.clips + newClips) }
                    if (newClips.size < uris.size) toast("Some files couldn't be read and were skipped")
                    player.seekTo(firstNew, 0)
                }
            }
        }.start()
    }

    private fun readClip(uri: Uri): Clip? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(this, uri)
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            if (d <= 0L) null else Clip(uri, displayName(uri) ?: "Clip", d, w, h, 0L, d)
        } catch (e: Exception) {
            null
        } finally {
            try { r.release() } catch (e: Exception) { }
        }
    }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun splitAtPlayhead() {
        if (state.clips.isEmpty()) return
        val i = player.currentMediaItemIndex.coerceIn(0, state.clips.size - 1)
        val c = state.clips[i]
        val cut = c.startMs + player.currentPosition
        if (cut - c.startMs < 300 || c.endMs - cut < 300) {
            toast("Pause inside the clip (not at its very start or end), then split")
            return
        }
        selected = i + 1
        update { st ->
            val list = st.clips.toMutableList()
            list[i] = c.copy(endMs = cut)
            list.add(i + 1, c.copy(startMs = cut))
            st.copy(clips = list)
        }
        toast("Split into clips ${i + 1} and ${i + 2}")
    }

    private fun duplicateClip() {
        if (state.clips.isEmpty()) return
        val i = selected
        update { st -> st.copy(clips = st.clips.toMutableList().apply { add(i + 1, st.clips[i]) }) }
    }

    private fun moveClip(dir: Int) {
        val i = selected
        val j = i + dir
        if (j < 0 || j >= state.clips.size) return
        selected = j
        update { st ->
            val list = st.clips.toMutableList()
            val t = list[i]; list[i] = list[j]; list[j] = t
            st.copy(clips = list)
        }
    }

    private fun deleteClip() {
        if (state.clips.isEmpty()) return
        val i = selected
        update { st -> st.copy(clips = st.clips.toMutableList().apply { removeAt(i) }) }
        toast("Clip deleted (tap ↶ to undo)")
    }

    // ---------------------------------------------------------------- rendering

    private fun renderAll() {
        renderTools()
        renderTimeline()
        renderPanel()
        undoBtn.alpha = if (undoStack.isEmpty()) 0.4f else 1f
        redoBtn.alpha = if (redoStack.isEmpty()) 0.4f else 1f
        exportBtn.isEnabled = !exporting
    }

    private fun renderTools() {
        toolRow.removeAllViews()
        Tool.values().forEach { t ->
            toolRow.addView(chip(t.label, t == tool) {
                tool = t
                hideKeyboard()
                renderTools()
                renderPanel()
            }, marginEnd(6))
        }
    }

    private fun renderTimeline() {
        timelineRow.removeAllViews()
        state.clips.forEachIndexed { i, c ->
            val b = baseButton("${i + 1}\n${fmt(c.lengthMs)}", if (i == selected) BLUE else SURFACE2)
            b.textSize = 11f
            b.setOnClickListener {
                selected = i
                player.seekTo(i, 0)
                renderTimeline()
                renderPanel()
            }
            val w = (dp(56) + (c.lengthMs / 1000).toInt() * dp(4)).coerceAtMost(dp(170))
            val lp = LinearLayout.LayoutParams(w, MATCH)
            lp.marginEnd = dp(4)
            timelineRow.addView(b, lp)
        }
        val add = baseButton("+", SURFACE2)
        add.textSize = 22f
        add.setOnClickListener { pickVideos.launch("video/*") }
        timelineRow.addView(add, LinearLayout.LayoutParams(dp(56), MATCH))

        if (state.clips.isEmpty()) {
            infoText.text = "Tap + to add videos"
        } else {
            val total = (state.clips.sumOf { it.lengthMs } / state.s.speed).toLong()
            val (w, h) = EffectsFactory.outputSize(state)
            infoText.text = "${state.clips.size} clip(s) · ${fmt(total)} · ${state.s.ratio.label} · export ${w}×${h}"
        }
    }

    private fun renderPanel() {
        panel.removeAllViews()
        if (state.clips.isEmpty() && tool != Tool.AUDIO) {
            panel.addView(label("Welcome! Add one or more videos to start editing.", 14f, TEXT))
            panel.addView(chip("+ Add videos", true) { pickVideos.launch("video/*") }, topMargin(10))
            return
        }
        when (tool) {
            Tool.EDIT -> editPanel()
            Tool.TRIM -> trimPanel()
            Tool.SPEED -> speedPanel()
            Tool.FILTER -> filterPanel()
            Tool.ADJUST -> adjustPanel()
            Tool.TEXT -> textPanel()
            Tool.AUDIO -> audioPanel()
            Tool.CANVAS -> canvasPanel()
            Tool.EXPORT -> exportPanel()
        }
    }

    private fun editPanel() {
        val c = state.clips[selected]
        heading("Clip ${selected + 1} of ${state.clips.size} · ${fmt(c.lengthMs)}")
        panel.addView(chipRow(listOf(
            chip("✂ Split at playhead", false) { splitAtPlayhead() },
            chip("⧉ Duplicate", false) { duplicateClip() },
            chip("◀ Move", false) { moveClip(-1) },
            chip("Move ▶", false) { moveClip(1) },
            chip("🗑 Delete", false) { deleteClip() }
        )), topMargin(8))
        panel.addView(label("Tip: pause the video where you want to cut, then tap Split. Tap a clip in the timeline to select it."), topMargin(10))
    }

    private fun trimPanel() {
        val c = state.clips[selected]
        heading("Trim clip ${selected + 1}")
        val info = label(trimText(c.startMs, c.endMs))
        val maxSec = (c.durationMs / 1000f).coerceAtLeast(0.5f)
        val rs = RangeSlider(this)
        rs.valueFrom = 0f
        rs.valueTo = maxSec
        rs.values = listOf((c.startMs / 1000f).coerceIn(0f, maxSec), (c.endMs / 1000f).coerceIn(0f, maxSec))
        rs.addOnChangeListener { s, _, _ ->
            info.text = trimText((s.values[0] * 1000).toLong(), (s.values[1] * 1000).toLong())
        }
        rs.addOnSliderTouchListener(object : RangeSlider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: RangeSlider) {}
            override fun onStopTrackingTouch(slider: RangeSlider) {
                var start = (slider.values[0] * 1000).toLong()
                var end = (slider.values[1] * 1000).toLong().coerceAtMost(c.durationMs)
                if (end - start < 300) {
                    toast("Clip must be at least 0.3s")
                    start = c.startMs; end = c.endMs
                }
                val i = selected
                update { st ->
                    val list = st.clips.toMutableList()
                    list[i] = list[i].copy(startMs = start, endMs = end)
                    st.copy(clips = list)
                }
            }
        })
        panel.addView(info, topMargin(4))
        panel.addView(rs, LinearLayout.LayoutParams(MATCH, WRAP))
        panel.addView(chip("Reset trim", false) {
            val i = selected
            update { st ->
                val list = st.clips.toMutableList()
                list[i] = list[i].copy(startMs = 0L, endMs = list[i].durationMs)
                st.copy(clips = list)
            }
        })
    }

    private fun trimText(a: Long, b: Long) = "Keep ${fmt(a)} → ${fmt(b)}  (${fmt(b - a)})"

    private fun speedPanel() {
        heading("Speed (all clips) · now ${speedLabel(state.s.speed)}")
        val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)
        panel.addView(chipRow(speeds.map { sp ->
            chip(speedLabel(sp), state.s.speed == sp) { update { it.copy(s = it.s.copy(speed = sp)) } }
        }), topMargin(8))
        panel.addView(label("Below 1x = slow motion, above 1x = fast forward. Voices keep their natural pitch."), topMargin(10))
    }

    private fun speedLabel(v: Float) = (if (v % 1f == 0f) v.toInt().toString() else v.toString()) + "x"

    private fun filterPanel() {
        heading("Filters")
        panel.addView(chipRow(Filter.values().map { f ->
            chip(f.label, state.s.filter == f) { update { it.copy(s = it.s.copy(filter = f)) } }
        }), topMargin(8))
        panel.addView(label("Fine-tune further in ☀ Adjust."), topMargin(10))
    }

    private fun adjustPanel() {
        val s = state.s
        heading("Adjust")
        addSlider("Brightness", -0.5f, 0.5f, s.brightness, { pct(it * 2) }) { v ->
            update { it.copy(s = it.s.copy(brightness = v)) }
        }
        addSlider("Contrast", -0.5f, 0.5f, s.contrast, { pct(it * 2) }) { v ->
            update { it.copy(s = it.s.copy(contrast = v)) }
        }
        addSlider("Saturation", -100f, 100f, s.saturation, { pct(it / 100f) }) { v ->
            update { it.copy(s = it.s.copy(saturation = v)) }
        }
        panel.addView(chip("Reset", false) {
            update { it.copy(s = it.s.copy(brightness = 0f, contrast = 0f, saturation = 0f)) }
        })
    }

    private fun pct(v: Float): String {
        val p = Math.round(v * 100)
        return if (p > 0) "+$p" else "$p"
    }

    private fun textPanel() {
        val s = state.s
        heading("Text / title")
        val et = EditText(this)
        et.setText(s.text)
        et.hint = "Type your title…"
        et.setTextColor(TEXT)
        et.setHintTextColor(MUTED)
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        panel.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        panel.addView(chipRow(listOf(
            chip("✔ Apply text", true) {
                hideKeyboard()
                val t = et.text.toString().trim()
                update { it.copy(s = it.s.copy(text = t)) }
            },
            chip("Remove", false) {
                hideKeyboard()
                update { it.copy(s = it.s.copy(text = "")) }
            }
        )), topMargin(4))
        addSlider("Size", 30f, 220f, s.textSize, { "${it.toInt()}" }) { v ->
            update { it.copy(s = it.s.copy(textSize = v)) }
        }
        val colors = listOf(
            "White" to Color.WHITE, "Yellow" to Color.parseColor("#FFD43B"),
            "Blue" to BLUE, "Red" to Color.parseColor("#FF4D4F"), "Black" to Color.BLACK
        )
        panel.addView(label("Colour"), topMargin(6))
        panel.addView(chipRow(colors.map { (n, col) ->
            chip(n, s.textColor == col) { update { it.copy(s = it.s.copy(textColor = col)) } }
        }), topMargin(4))
        panel.addView(label("Position"), topMargin(6))
        panel.addView(chipRow(TextPos.values().map { p ->
            chip(p.label, s.textPos == p) { update { it.copy(s = it.s.copy(textPos = p)) } }
        }), topMargin(4))
    }

    private fun audioPanel() {
        val s = state.s
        heading("Audio")
        if (s.musicUri == null) {
            panel.addView(chip("🎵 Add background music", true) { pickMusic.launch("audio/*") }, topMargin(6))
        } else {
            panel.addView(label("Music: ${s.musicName}", 13f, TEXT), topMargin(4))
            panel.addView(chipRow(listOf(
                chip("Change", false) { pickMusic.launch("audio/*") },
                chip("Remove music", false) { update { it.copy(s = it.s.copy(musicUri = null, musicName = "")) } }
            )), topMargin(4))
            addSlider("Music volume", 0f, 1f, s.musicVolume, { "${Math.round(it * 100)}%" }) { v ->
                update { it.copy(s = it.s.copy(musicVolume = v)) }
            }
        }
        addSlider("Original video volume", 0f, 1f, s.originalVolume, { "${Math.round(it * 100)}%" }) { v ->
            update { it.copy(s = it.s.copy(originalVolume = v)) }
        }
        panel.addView(chip(if (s.muteOriginal) "🔇 Original muted (tap to unmute)" else "🔊 Mute original sound", s.muteOriginal) {
            update { it.copy(s = it.s.copy(muteOriginal = !it.s.muteOriginal)) }
        })
        panel.addView(label("Music loops automatically to fit your video."), topMargin(6))
    }

    private fun canvasPanel() {
        val s = state.s
        heading("Canvas & orientation")
        panel.addView(chipRow(Ratio.values().map { r ->
            chip(r.label, s.ratio == r) { update { it.copy(s = it.s.copy(ratio = r)) } }
        }), topMargin(8))
        panel.addView(chipRow(listOf(
            chip("⟳ Rotate 90° (now ${s.rotation}°)", false) {
                update { it.copy(s = it.s.copy(rotation = (it.s.rotation + 90) % 360)) }
            },
            chip("⇋ Mirror", s.flipH) { update { it.copy(s = it.s.copy(flipH = !it.s.flipH)) } }
        )), topMargin(8))
        panel.addView(label("Changing the ratio crops the video to fill the new frame."), topMargin(8))
    }

    private fun exportPanel() {
        val s = state.s
        heading("Export")
        panel.addView(chipRow(listOf(720, 1080).map { r ->
            chip("${r}p", s.resolution == r) { update { it.copy(s = it.s.copy(resolution = r)) } }
        }), topMargin(8))
        val (w, h) = EffectsFactory.outputSize(state)
        val total = (state.clips.sumOf { it.lengthMs } / s.speed).toLong()
        panel.addView(label("Output: ${w}×${h} MP4 · ${fmt(total)} · saved to Movies/ManishStudio", 13f, TEXT), topMargin(8))
        panel.addView(chip(if (exporting) "Exporting…" else "⬆ Export video", true) { startExport() }, topMargin(10))
    }

    // ---------------------------------------------------------------- export

    private fun startExport() {
        if (exporting) return
        if (state.clips.isEmpty()) { toast("Add a video first"); return }
        player.pause()
        val composition = try {
            EffectsFactory.composition(state)
        } catch (e: Exception) {
            toast("Can't export: ${e.message}")
            return
        }
        exporting = true
        progress.progress = 0
        progress.visibility = View.VISIBLE
        renderAll()
        toast("Exporting… keep the app open")
        val out = File(cacheDir, "export_${System.currentTimeMillis()}.mp4")

        val transformer = Transformer.Builder(this)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finishExport()
                    saveToGallery(out)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    finishExport()
                    out.delete()
                    val cause = exportException.cause?.message ?: ""
                    toast("Export failed (${exportException.errorCodeName}) ${exportException.message} $cause")
                }
            })
            .build()

        try {
            transformer.start(composition, out.absolutePath)
        } catch (e: Exception) {
            finishExport()
            toast("Export failed: ${e.message}")
            return
        }

        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                if (!exporting) return
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    progress.progress = holder.progress
                }
                handler.postDelayed(this, 300)
            }
        })
    }

    private fun finishExport() {
        exporting = false
        handler.removeCallbacksAndMessages(null)
        progress.visibility = View.GONE
        renderAll()
    }

    private fun saveToGallery(file: File) {
        try {
            val values = ContentValues()
            values.put(MediaStore.Video.Media.DISPLAY_NAME, "ManishStudio_${System.currentTimeMillis()}.mp4")
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ManishStudio")
            }
            val target = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (target == null) { toast("Could not save to gallery"); return }
            contentResolver.openOutputStream(target)?.use { o -> file.inputStream().use { it.copyTo(o) } }
            file.delete()
            toast("✅ Saved to Movies/ManishStudio")
        } catch (e: Exception) {
            toast("Save failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- UI helpers

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun fmt(ms: Long): String {
        val m = ms / 60000
        val sec = (ms % 60000) / 1000f
        return String.format("%d:%04.1f", m, sec)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    private fun marginEnd(v: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(WRAP, WRAP)
        lp.marginEnd = dp(v)
        return lp
    }

    private fun topMargin(v: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(WRAP, WRAP)
        lp.topMargin = dp(v)
        return lp
    }

    private fun label(t: String, size: Float = 12f, color: Int = MUTED): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.textSize = size
        tv.setTextColor(color)
        return tv
    }

    private fun heading(t: String) {
        val tv = label(t, 15f, TEXT)
        tv.setTypeface(tv.typeface, Typeface.BOLD)
        panel.addView(tv)
    }

    private fun baseButton(t: String, bg: Int): MaterialButton {
        val b = MaterialButton(this)
        b.text = t
        b.isAllCaps = false
        b.setTextColor(if (bg == BLUE) Color.WHITE else TEXT)
        b.backgroundTintList = ColorStateList.valueOf(bg)
        b.cornerRadius = dp(10)
        b.insetTop = 0
        b.insetBottom = 0
        b.minWidth = 0
        b.minimumWidth = 0
        b.setPadding(dp(8), 0, dp(8), 0)
        return b
    }

    private fun smallButton(t: String, bg: Int, onClick: () -> Unit): MaterialButton {
        val b = baseButton(t, bg)
        b.textSize = 15f
        b.minHeight = dp(40)
        b.minimumHeight = dp(40)
        b.setPadding(dp(14), 0, dp(14), 0)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun chip(t: String, on: Boolean, onClick: () -> Unit): MaterialButton {
        val b = baseButton(t, if (on) BLUE else SURFACE2)
        b.textSize = 13f
        b.cornerRadius = dp(18)
        b.minHeight = dp(38)
        b.minimumHeight = dp(38)
        b.setPadding(dp(14), 0, dp(14), 0)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun chipRow(views: List<View>): View {
        val row = LinearLayout(this)
        views.forEach { row.addView(it, marginEnd(6)) }
        val sc = HorizontalScrollView(this)
        sc.isHorizontalScrollBarEnabled = false
        sc.addView(row)
        return sc
    }

    private fun addSlider(
        name: String, from: Float, to: Float, value: Float,
        show: (Float) -> String, onDone: (Float) -> Unit
    ) {
        val lbl = label("$name: ${show(value)}", 13f, TEXT)
        val sl = Slider(this)
        sl.valueFrom = from
        sl.valueTo = to
        sl.value = value.coerceIn(from, to)
        sl.addOnChangeListener { _, v, _ -> lbl.text = "$name: ${show(v)}" }
        sl.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) { onDone(slider.value) }
        })
        panel.addView(lbl, topMargin(6))
        panel.addView(sl, LinearLayout.LayoutParams(MATCH, WRAP))
    }
}
