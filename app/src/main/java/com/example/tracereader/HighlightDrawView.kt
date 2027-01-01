package com.example.tracereader

import android.graphics.Canvas
import android.graphics.RectF
import android.view.View

// Non-touchable layer that draws the highlight. It spans the full reading width,
// so words near the screen edge are not clipped by the touch-safe inset.
class HighlightDrawView(private val service: ReaderAccessibilityService) : View(service) {

    private val loc = IntArray(2)
    private val local = RectF()
    private var activeRect: RectF? = null

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        getLocationOnScreen(loc)
    }

    fun show(rect: RectF) {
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
        service.renderer.draw(canvas, local)
    }
}
