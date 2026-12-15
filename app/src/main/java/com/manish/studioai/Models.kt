package com.manish.studioai

import android.graphics.Color
import android.net.Uri

data class Clip(
    val uri: Uri,
    val name: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val startMs: Long,
    val endMs: Long
) {
    val lengthMs: Long get() = endMs - startMs
}

enum class Filter(val label: String) {
    NONE("Original"), BW("B&W"), WARM("Warm"), COOL("Cool"),
    VIVID("Vivid"), FADE("Fade"), INVERT("Invert")
}

enum class Ratio(val label: String, val value: Float) {
    ORIGINAL("Original", 0f), R9_16("9:16 Reels", 9f / 16f), R16_9("16:9 YouTube", 16f / 9f),
    R1_1("1:1 Square", 1f), R4_5("4:5 Post", 0.8f), R4_3("4:3", 4f / 3f)
}

enum class TextPos(val label: String) { TOP("Top"), CENTER("Center"), BOTTOM("Bottom") }

data class Settings(
    val speed: Float = 1f,
    val filter: Filter = Filter.NONE,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val text: String = "",
    val textSize: Float = 90f,
    val textColor: Int = Color.WHITE,
    val textPos: TextPos = TextPos.BOTTOM,
    val ratio: Ratio = Ratio.ORIGINAL,
    val rotation: Int = 0,
    val flipH: Boolean = false,
    val muteOriginal: Boolean = false,
    val originalVolume: Float = 1f,
    val musicUri: Uri? = null,
    val musicName: String = "",
    val musicVolume: Float = 0.7f,
    val resolution: Int = 1080
)

data class EditorState(
    val clips: List<Clip> = emptyList(),
    val s: Settings = Settings()
)
