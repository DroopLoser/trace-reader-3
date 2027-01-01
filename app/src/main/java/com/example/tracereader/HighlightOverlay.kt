package com.example.tracereader

import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot

// Touch router for highlight mode. Single-finger drags highlight words.
// Taps, long presses, pinches and vertical swipes are handed off to the service.
class HighlightOverlay(private val service: ReaderAccessibilityService) : View(service) {

    private val slop = ViewConfiguration.get(service).scaledTouchSlop
    private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val swipeMinPx = 48f * resources.displayMetrics.density

    private val loc = IntArray(2)

    // Single-finger state
    private var touchDown = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var downTime = 0L
    private var moved = false
    private var multiTouch = false
    private var longPressFired = false
        // True for a whole touch sequence that started while a replayed gesture was running
    private var ignoring = false
        // Word last reported for feedback. Reset on each new touch.
    private var lastHitKey: String? = null

    // Two-finger pinch state (screen coordinates)
    private var primaryId = MotionEvent.INVALID_POINTER_ID
    private var secondaryId = MotionEvent.INVALID_POINTER_ID
    private val path1 = Path()
    private val path2 = Path()
    private var p1StartX = 0f
    private var p1StartY = 0f
    private var p1LastX = 0f
    private var p1LastY = 0f
    private var p2StartX = 0f
    private var p2StartY = 0f
    private var p2LastX = 0f
    private var p2LastY = 0f
    private var pinchStartTime = 0L
    private var lastSampleTime = 0L
    private var pinchRecorded = false

    private val longPressRunnable = Runnable { onLongPress() }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        getLocationOnScreen(loc)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            ignoring = service.replayBusy()
        }
        if (ignoring) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                ignoring = false
            }
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetGesture()
                primaryId = e.getPointerId(0)
                downRawX = e.rawX
                downRawY = e.rawY
                lastRawX = e.rawX
                lastRawY = e.rawY
                downTime = e.downTime
                touchDown = true
                highlightAt(e.rawX, e.rawY)
                postDelayed(longPressRunnable, longPressMs)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multiTouch = true
                removeCallbacks(longPressRunnable)
                service.clearHighlight()
                if (secondaryId == MotionEvent.INVALID_POINTER_ID) startPinch(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (longPressFired) return true
                if (multiTouch) {
                    if (pinchRecorded) samplePinch(e)
                    return true
                }
                lastRawX = e.rawX
                lastRawY = e.rawY
                if (!moved && hypot(e.rawX - downRawX, e.rawY - downRawY) > slop) {
                    moved = true
                    removeCallbacks(longPressRunnable)
                }
                if (moved) highlightAt(e.rawX, e.rawY)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (pinchRecorded) {
                    finalPinchSample(e)
                    pinchRecorded = false
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                if (multiTouch) {
                    if (secondaryId != MotionEvent.INVALID_POINTER_ID && pinchTravel() > slop) {
                        service.replayPinch(
                            Path(path1),
                            Path(path2),
                            (e.eventTime - pinchStartTime).coerceIn(120L, 900L)
                        )
                    }
                } else if (!longPressFired) {
                    finishSingleTouch(e)
                }
                service.clearHighlight()
                resetGesture()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                service.clearHighlight()
                resetGesture()
            }
        }
        return true
    }

    // Called by the service after new word boxes arrive, so the held word stays highlighted
    fun rehighlightIfActive() {
        if (touchDown && !multiTouch && !longPressFired) {
            highlightAt(lastRawX, lastRawY)
        }
    }

    private fun startPinch(e: MotionEvent) {
        secondaryId = e.getPointerId(e.actionIndex)
        val p1 = screenPoint(e, primaryId)
        val p2 = screenPoint(e, secondaryId)
        if (p1 == null || p2 == null) {
            secondaryId = MotionEvent.INVALID_POINTER_ID
            return
        }
        p1StartX = p1.first
        p1StartY = p1.second
        p1LastX = p1.first
        p1LastY = p1.second
        p2StartX = p2.first
        p2StartY = p2.second
        p2LastX = p2.first
        p2LastY = p2.second
        path1.reset()
        path1.moveTo(p1.first, p1.second)
        path2.reset()
        path2.moveTo(p2.first, p2.second)
        pinchStartTime = e.eventTime
        lastSampleTime = e.eventTime
        pinchRecorded = true
    }

    private fun samplePinch(e: MotionEvent) {
        if (e.eventTime - lastSampleTime < 16L) return
        val p1 = screenPoint(e, primaryId) ?: return
        val p2 = screenPoint(e, secondaryId) ?: return
        path1.lineTo(p1.first, p1.second)
        path2.lineTo(p2.first, p2.second)
        p1LastX = p1.first
        p1LastY = p1.second
        p2LastX = p2.first
        p2LastY = p2.second
        lastSampleTime = e.eventTime
    }

    // Records the exact final positions while both pointers are still in the event
    private fun finalPinchSample(e: MotionEvent) {
        val p1 = screenPoint(e, primaryId)
        val p2 = screenPoint(e, secondaryId)
        if (p1 != null && p2 != null) {
            path1.lineTo(p1.first, p1.second)
            path2.lineTo(p2.first, p2.second)
            p1LastX = p1.first
            p1LastY = p1.second
            p2LastX = p2.first
            p2LastY = p2.second
        }
    }

    private fun pinchTravel(): Float = maxOf(
        hypot(p1LastX - p1StartX, p1LastY - p1StartY),
        hypot(p2LastX - p2StartX, p2LastY - p2StartY)
    )

    private fun finishSingleTouch(e: MotionEvent) {
        if (!moved) {
            if (service.settings.replayTaps) service.performTap(downRawX, downRawY)
            return
        }
        val dx = e.rawX - downRawX
        val dy = e.rawY - downRawY
        val vertical = abs(dy) > abs(dx) && abs(dy) >= swipeMinPx
        if (vertical && service.settings.replaySwipes) {
            service.replaySwipe(downRawX, downRawY, e.rawX, e.rawY, e.eventTime - downTime)
        }
    }

    private fun onLongPress() {
        if (moved || multiTouch) return
        longPressFired = true
        service.clearHighlight()
        service.replayLongPress(downRawX, downRawY)
    }

    private fun highlightAt(x: Float, y: Float) {
        val hit = service.wordAt(x, y)
        if (hit == null) {
            service.clearHighlight()
            service.requestRescan()
            return
        }
        val key = "${hit.word}@${hit.rect.left.toInt()},${hit.rect.top.toInt()}"
        if (key != lastHitKey) {
            lastHitKey = key
            service.onWordFeedback()
        }
        service.renderer.onWordChanged(key)
        service.showHighlight(hit.rect)
    }

    // Converts a pointer to screen coordinates. Uses getX/getY, which work on API 26 for any pointer.
    private fun screenPoint(e: MotionEvent, pointerId: Int): Pair<Float, Float>? {
        val idx = e.findPointerIndex(pointerId)
        if (idx < 0) return null
        return Pair(e.getX(idx) + loc[0], e.getY(idx) + loc[1])
    }

    private fun resetGesture() {
        removeCallbacks(longPressRunnable)
        touchDown = false
        moved = false
        multiTouch = false
        longPressFired = false
        primaryId = MotionEvent.INVALID_POINTER_ID
        secondaryId = MotionEvent.INVALID_POINTER_ID
        pinchRecorded = false
        lastHitKey = null
    }

    override fun onDetachedFromWindow() {
        resetGesture()
        super.onDetachedFromWindow()
    }
}
