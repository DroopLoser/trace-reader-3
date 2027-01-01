package com.example.tracereader

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

// Non-touchable layer. It draws the hovered word as a solid box in the highlight colour.
// The box is slightly larger than the word, so the app's own text underneath is covered.
class HighlightDrawView(private val service: ReaderAccessibilityService) : View(service) {

    private val density = resources.displayMetrics.density
    private val loc = IntArray(2)
    private val local = RectF()
    private var activeRect: RectF? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cover = 3f * density
    private val corner = 6f * density

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        getLocationOnScreen(loc)
    }

    // The word argument is accepted for compatibility with the overlay. It is not drawn.
    fun show(rect: RectF, word: String = "") {
        activeRect = RectF(rect)
        invalidate()
    }

    fun clear() {
        if (activeRect != null) {
            activeRect = null
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val r = activeRect ?: return
        local.set(r)
        local.offset(-loc[0].toFloat(), -loc[1].toFloat())

        val box = RectF(local).apply { inset(-cover, -cover) }
        fillPaint.color = service.renderer.solidColor()
        canvas.drawRoundRect(box, corner, corner, fillPaint)
    }
}
