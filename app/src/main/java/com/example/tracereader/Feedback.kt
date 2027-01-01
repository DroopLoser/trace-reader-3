package com.example.tracereader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class SoundType(val label: String) {
    WOOD("Wood tap"),
    TICK("Soft tick"),
    POP("Pop"),
    DROP("Water drop"),
    MARIMBA("Marimba"),
    BELL("Bell")
}

private class ToneSpec(
    val ms: Int,
    val f0: Double,
    val f1: Double,
    val decay: Double,
    val partials: List<Pair<Double, Double>>
)

private fun toneSpec(t: SoundType): ToneSpec = when (t) {
    SoundType.WOOD -> ToneSpec(70, 700.0, 520.0, 55.0, listOf(1.0 to 1.0, 2.0 to 0.35))
    SoundType.TICK -> ToneSpec(30, 2400.0, 2400.0, 160.0, listOf(1.0 to 1.0))
    SoundType.POP -> ToneSpec(90, 380.0, 900.0, 45.0, listOf(1.0 to 1.0, 2.0 to 0.2))
    SoundType.DROP -> ToneSpec(280, 1500.0, 450.0, 14.0, listOf(1.0 to 1.0, 2.0 to 0.15))
    SoundType.MARIMBA -> ToneSpec(320, 523.0, 523.0, 12.0, listOf(1.0 to 1.0, 4.0 to 0.25, 10.0 to 0.05))
    SoundType.BELL -> ToneSpec(700, 880.0, 880.0, 5.0, listOf(1.0 to 1.0, 2.756 to 0.5, 5.404 to 0.25, 8.93 to 0.12))
}

// Plays a short sound and a short vibration when a new word is highlighted.
class WordFeedback(context: Context) {

    private val sampleRate = 44100

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    // Built once at startup so playback has no delay
    private val tracks: Map<SoundType, AudioTrack> = SoundType.values().mapNotNull { type ->
        buildTrack(synth(type))?.let { type to it }
    }.toMap()

    fun vibrate() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        v.vibrate(VibrationEffect.createOneShot(15L, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun play(type: SoundType) {
        val t = tracks[type] ?: return
        t.stop()
        t.reloadStaticData()
        t.play()
    }

    fun release() {
        tracks.values.forEach { it.release() }
    }

    // Sum of sine partials with their own pitch, length and decay. No noise.
    private fun synth(type: SoundType): ShortArray {
        val s = toneSpec(type)
        val n = sampleRate * s.ms / 1000
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val progress = i.toDouble() / n
            val freq = s.f0 + (s.f1 - s.f0) * progress
            phase += 2 * PI * freq / sampleRate
            val t = i.toDouble() / sampleRate
            val env = exp(-t * s.decay)
            // 2 ms fade-in so the start does not click
            val attack = minOf(1.0, i / (sampleRate * 0.002))
            var v = 0.0
            for ((ratio, gain) in s.partials) v += gain * sin(phase * ratio)
            val sample = (v * env * attack * 0.4).coerceIn(-1.0, 1.0)
            out[i] = (sample * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun buildTrack(samples: ShortArray): AudioTrack? {
        return try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
                .also { it.write(samples, 0, samples.size) }
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
