package com.manish.studioai

import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.google.common.collect.ImmutableList

object EffectsFactory {

    fun mediaItem(c: Clip): MediaItem =
        MediaItem.Builder()
            .setUri(c.uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(c.startMs)
                    .setEndPositionMs(c.endMs)
                    .build()
            ).build()

    /** Export size, based on the first clip, the chosen ratio and resolution. */
    fun outputSize(st: EditorState): Pair<Int, Int> {
        val first = st.clips.firstOrNull()
        var w = first?.width ?: 0
        var h = first?.height ?: 0
        if (w <= 0 || h <= 0) { w = 1080; h = 1920 }
        if (st.s.rotation % 180 != 0) { val t = w; w = h; h = t }
        val ratio = if (st.s.ratio == Ratio.ORIGINAL) w.toFloat() / h else st.s.ratio.value
        val short = st.s.resolution.toFloat()
        val ow: Float
        val oh: Float
        if (ratio < 1f) { ow = short; oh = short / ratio } else { oh = short; ow = short * ratio }
        return even(ow) to even(oh)
    }

    private fun even(v: Float): Int { val i = v.toInt(); return if (i % 2 == 0) i else i + 1 }

    fun videoEffects(st: EditorState, forExport: Boolean): List<Effect> {
        val s = st.s
        val list = mutableListOf<Effect>()

        if (forExport && s.speed != 1f) list.add(SpeedChangeEffect(s.speed))

        if (s.rotation != 0 || s.flipH) {
            list.add(
                ScaleAndRotateTransformation.Builder()
                    .setRotationDegrees(((360 - s.rotation) % 360).toFloat())
                    .setScale(if (s.flipH) -1f else 1f, 1f)
                    .build()
            )
        }

        if (forExport) {
            val (w, h) = outputSize(st)
            list.add(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
        } else if (s.ratio != Ratio.ORIGINAL) {
            list.add(Presentation.createForAspectRatio(s.ratio.value, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
        }

        when (s.filter) {
            Filter.NONE -> {}
            Filter.BW -> list.add(RgbFilter.createGrayscaleFilter())
            Filter.INVERT -> list.add(RgbFilter.createInvertedFilter())
            Filter.WARM -> list.add(RgbAdjustment.Builder().setRedScale(1.15f).setGreenScale(1.03f).setBlueScale(0.85f).build())
            Filter.COOL -> list.add(RgbAdjustment.Builder().setRedScale(0.88f).setGreenScale(1.0f).setBlueScale(1.15f).build())
            Filter.VIVID -> {
                list.add(HslAdjustment.Builder().adjustSaturation(35f).build())
                list.add(Contrast(0.15f))
            }
            Filter.FADE -> {
                list.add(HslAdjustment.Builder().adjustSaturation(-40f).build())
                list.add(Contrast(-0.2f))
                list.add(Brightness(0.06f))
            }
        }

        if (s.brightness != 0f) list.add(Brightness(s.brightness))
        if (s.contrast != 0f) list.add(Contrast(s.contrast))
        if (s.saturation != 0f) list.add(HslAdjustment.Builder().adjustSaturation(s.saturation).build())

        if (s.text.isNotBlank()) {
            val pad = "\n".repeat(6)
            val content = when (s.textPos) {
                TextPos.TOP -> s.text + pad
                TextPos.CENTER -> s.text
                TextPos.BOTTOM -> pad + s.text
            }
            val span = SpannableString(content)
            val flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            span.setSpan(ForegroundColorSpan(s.textColor), 0, content.length, flags)
            span.setSpan(AbsoluteSizeSpan(s.textSize.toInt()), 0, content.length, flags)
            span.setSpan(StyleSpan(Typeface.BOLD), 0, content.length, flags)
            val overlay: TextureOverlay = TextOverlay.createStaticTextOverlay(span)
            list.add(OverlayEffect(ImmutableList.of(overlay)))
        }
        return list
    }

    /** Fresh processor instances for every clip (audio processors keep state). */
    private fun clipAudio(s: Settings): List<AudioProcessor> {
        val list = mutableListOf<AudioProcessor>()
        if (s.speed != 1f) {
            val sonic = SonicAudioProcessor()
            sonic.setSpeed(s.speed)
            sonic.setPitch(1f)
            list.add(sonic)
        }
        if (s.originalVolume != 1f) list.add(VolumeProcessor(s.originalVolume))
        return list
    }

    fun composition(st: EditorState): Composition {
        val s = st.s
        val items = st.clips.map { c ->
            EditedMediaItem.Builder(mediaItem(c))
                .setRemoveAudio(s.muteOriginal)
                .setEffects(Effects(clipAudio(s), videoEffects(st, forExport = true)))
                .build()
        }
        val sequences = mutableListOf(EditedMediaItemSequence(items))
        val music = s.musicUri
        if (music != null) {
            val musicItem = EditedMediaItem.Builder(MediaItem.fromUri(music))
                .setRemoveVideo(true)
                .setEffects(Effects(listOf<AudioProcessor>(VolumeProcessor(s.musicVolume)), listOf<Effect>()))
                .build()
            sequences.add(EditedMediaItemSequence(listOf(musicItem), true))
        }
        return Composition.Builder(sequences).build()
    }
}
