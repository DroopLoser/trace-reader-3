package com.example.tracereader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.random.Random

class HighlightRenderer(context: Context, private val settings: SettingsStore) {

    companion object {
        private val GLOW_ALPHA = intArrayOf(0x66, 0x3A, 0x22)
    }

    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val tmp = RectF()
    private val corner = 6f * density
    private val glowStep = 3f * density
    private val underlineThickness = 3.5f * density

    private var style = HighlightStyle.ROUNDED
    private var color = SettingsStore.DEFAULT_COLOR
    private var randomizer = false
    private var lastWordKey: String? = null

    private var gradient: LinearGradient? = null
    private var pattern: BitmapShader? = null
    private var patternBitmap: Bitmap? = null

    init {
        reload()
    }

    // Reads style, color and randomizer from settings and rebuilds the cached shaders
    fun reload() {
        style = settings.style
        color = settings.highlightColor
        randomizer = settings.allRandomizer
        lastWordKey = null
        rebuild()
    }

    // Called once per word. With the randomizer on, a new color is picked only when the word changes.
    fun onWordChanged(key: String) {
        if (!randomizer || key == lastWordKey) return
        lastWordKey = key
        color = SettingsStore.randomHighlightColor()
        rebuild()
    }

    fun release() {
        patternBitmap?.recycle()
        patternBitmap = null
        pattern = null
        gradient = null
    }

        // Current highlight colour at full opacity. Used by the solid word mode.
    fun solidColor(): Int = withAlpha(color, 0xFF)

    // Rect is in the drawing canvas's coordinates
    fun draw(canvas: Canvas, rect: RectF) {
        when (style) {
            HighlightStyle.SOLID -> {
                paint.shader = null
                paint.color = withAlpha(color, 0x80)
                canvas.drawRect(rect, paint)
            }
            HighlightStyle.SOLID_FULL -> {
                paint.shader = null
                paint.color = withAlpha(color, 0xFF)
                canvas.drawRect(rect, paint)
            }
            HighlightStyle.ROUNDED -> {
                paint.shader = null
                paint.color = withAlpha(color, 0x88)
                canvas.drawRoundRect(rect, corner, corner, paint)
            }
            HighlightStyle.GRADIENT -> {
                val g = gradient ?: return
                matrix.reset()
                matrix.setScale(rect.width(), rect.height())
                matrix.postTranslate(rect.left, rect.top)
                g.setLocalMatrix(matrix)
                useShader(g)
                canvas.drawRoundRect(rect, corner, corner, paint)
            }
            HighlightStyle.STRIPES, HighlightStyle.DOTS, HighlightStyle.NOISE -> {
                val s = pattern ?: return
                useShader(s)
                canvas.drawRoundRect(rect, corner, corner, paint)
            }
            HighlightStyle.GLOW -> {
                paint.shader = null
                for (i in 3 downTo 1) {
                    tmp.set(rect)
                    tmp.inset(-glowStep * i, -glowStep * i)
                    paint.color = withAlpha(color, GLOW_ALPHA[i - 1])
                    val r = corner + glowStep * i
                    canvas.drawRoundRect(tmp, r, r, paint)
                }
            }
            HighlightStyle.UNDERLINE -> {
                paint.shader = null
                paint.color = withAlpha(color, 0xDD)
                tmp.set(rect.left, rect.bottom - underlineThickness, rect.right, rect.bottom)
                val r = underlineThickness / 2f
                canvas.drawRoundRect(tmp, r, r, paint)
            }
        }
    }

    private fun useShader(s: Shader) {
        paint.shader = s
        paint.color = Color.WHITE
    }

    private fun rebuild() {
        gradient = null
        pattern = null
        patternBitmap?.recycle()
        patternBitmap = null
        when (style) {
            HighlightStyle.GRADIENT -> {
                gradient = LinearGradient(
                    0f, 0f, 1f, 0f,
                    withAlpha(color, 0xAA),
                    withAlpha(shiftHue(color, 35f), 0xAA),
                    Shader.TileMode.CLAMP
                )
            }
            HighlightStyle.STRIPES -> setPattern(stripeTile())
            HighlightStyle.DOTS -> setPattern(dotTile())
            HighlightStyle.NOISE -> setPattern(noiseTile())
            else -> Unit
        }
    }

    private fun setPattern(bmp: Bitmap) {
        patternBitmap = bmp
        pattern = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun stripeTile(): Bitmap {
        val base = color
        val size = (10f * density).toInt().coerceAtLeast(4)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(base, 0xB0)
            strokeWidth = 2f * density
        }
        val s = size.toFloat()
        canvas.drawLine(0f, 0f, s, s, p)
        return bmp
    }

    private fun dotTile(): Bitmap {
        val base = color
        val size = (12f * density).toInt().coerceAtLeast(6)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(base, 0xCC)
        }
        val half = size / 2f
        canvas.drawCircle(half, half, 2f * density, p)
        return bmp
    }

    private fun noiseTile(): Bitmap {
        val n = 64
        val rnd = Random(1234)
        val rgb = color and 0x00FFFFFF
        val pixels = IntArray(n * n) { (rnd.nextInt(0, 120) shl 24) or rgb }
        return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
    }

    private fun withAlpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a shl 24)

    private fun shiftHue(c: Int, degrees: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[0] = (hsv[0] + degrees) % 360f
        return Color.HSVToColor(hsv)
    }
}
