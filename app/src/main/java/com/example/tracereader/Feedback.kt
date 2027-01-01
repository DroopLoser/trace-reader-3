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
import kotlin.random.Random

// Plays a short click and a short vibration when a new word is highlighted.
class WordFeedback(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val sampleRate = 44100
    private val click: AudioTrack? = buildClick()

    fun vibrate() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        v.vibrate(VibrationEffect.createOneShot(15L, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun playClick() {
        val t = click ?: return
        t.stop()
        t.reloadStaticData()
        t.play()
    }

    fun release() {
        click?.release()
    }

    // 40 ms synthesized clunk: a short low tone with a fast-decaying noise burst
    private fun buildClick(): AudioTrack? {
        val n = sampleRate * 40 / 1000
        val samples = ShortArray(n) { i ->
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 90.0)
            val tone = sin(2 * PI * 320.0 * t)
            val noise = Random.nextDouble(-1.0, 1.0)
            val v = (0.6 * tone + 0.4 * noise) * env * 0.5
            (v * Short.MAX_VALUE).toInt().toShort()
        }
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
