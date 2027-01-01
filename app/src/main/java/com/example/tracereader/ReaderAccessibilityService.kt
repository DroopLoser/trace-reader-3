package com.example.tracereader

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.widget.LinearLayout
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import kotlin.math.hypot

class ReaderAccessibilityService : AccessibilityService() {

    companion object {
        const val REFRESH_DEBOUNCE_MS = 280L
        const val REFRESH_MAX_WAIT_MS = 750L
        const val MIN_SCAN_INTERVAL_MS = 450L
        const val SWIPE_EARLY_REFRESH_MS = 350L
        const val SWIPE_SETTLE_REFRESH_MS = 1100L
        const val EXIT_GRACE_MS = 400L
        const val ZOOM_IDLE_RESUME_MS = 2000L
        const val ZOOM_MAX_PAUSE_MS = 6000L
        const val LONG_PRESS_IDLE_RESUME_MS = 3500L
        const val LONG_PRESS_MAX_PAUSE_MS = 8000L
    }

    enum class Mode { OFF, ACTIVE, PAUSED }
    enum class PauseReason { ZOOM, LONG_PRESS }

    lateinit var settings: SettingsStore
        private set

    lateinit var renderer: HighlightRenderer
        private set

    private lateinit var snapshotter: WordSnapshotter
    private lateinit var wm: WindowManager
    private lateinit var button: TextView
    private lateinit var buttonLp: WindowManager.LayoutParams
    private var buttonAttached = false

    private var drawView: HighlightDrawView? = null
    private var touchOverlay: HighlightOverlay? = null

    private var mode = Mode.OFF
    private var foregroundPkg: String? = null
    private var gestureInFlight = false
    private var lastThrottle = 0L

    private var pauseReason: PauseReason? = null
    private var pauseStartAt = 0L
    private var pauseIdleDelayMs = ZOOM_IDLE_RESUME_MS
    private var pauseMaxCapMs = ZOOM_MAX_PAUSE_MS

    private var firstPendingRefreshAt = 0L
    private var lastScanStartAt = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val refreshRunnable = Runnable { runScheduledSnapshot() }
    private val settleRunnable = Runnable { if (mode == Mode.ACTIVE) snapshot() }
    private val autoResumeRunnable = Runnable { onAutoResumeTick() }
    private var pendingExitRunnable: Runnable? = null
    private var replayWatchdog: Runnable? = null
    private lateinit var feedback: WordFeedback
    private var pendingReplay: PendingReplay? = null
    private var lastReplayEndAt = 0L
    private var replayToken = 0

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        handler.post { onPrefChanged(key) }
    }

    // ---- Lifecycle ----

    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        settings = SettingsStore(this)
        renderer = HighlightRenderer(this, settings)
        feedback = WordFeedback(this)
        snapshotter = WordSnapshotter(this, resources.displayMetrics.density) { screenSize().x }
        snapshotter.onUpdated = {
            if (!gestureInFlight) {
                drawView?.invalidate()
                touchOverlay?.rehighlightIfActive()
            }
        }
        
        settings.register(prefsListener)
        createButton()
        refreshForeground()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::settings.isInitialized) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                refreshForeground()
                if (mode == Mode.ACTIVE) scheduleRefresh(250L)
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> refreshForeground()
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (mode == Mode.ACTIVE) scheduleRefresh(REFRESH_DEBOUNCE_MS)
                if (mode == Mode.PAUSED) extendAutoResume()
                throttledRefresh()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (mode == Mode.ACTIVE) scheduleRefresh(REFRESH_DEBOUNCE_MS)
                if (mode == Mode.PAUSED) extendAutoResume()
                throttledRefresh()
            }
        }
    }

    private fun throttledRefresh() {
        val now = SystemClock.uptimeMillis()
        if (now - lastThrottle >= 250L) {
            lastThrottle = now
            refreshForeground()
        }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::buttonLp.isInitialized) return
        clampButton()
        if (buttonAttached) safeUpdate(button, buttonLp)
        drawView?.let { safeUpdate(it, drawOverlayParams()) }
        touchOverlay?.let { safeUpdate(it, touchOverlayParams()) }
        drawView?.invalidate()
        snapshotter.clear()
        if (mode == Mode.ACTIVE) snapshot()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pendingExitRunnable = null
        replayWatchdog = null
        if (::settings.isInitialized) settings.unregister(prefsListener)
        closePanel()
        removeOverlay()
        if (::button.isInitialized) removeButton()
        if (::snapshotter.isInitialized) snapshotter.shutdown()
        if (::renderer.isInitialized) renderer.release()
        if (::feedback.isInitialized) feedback.release()
        mode = Mode.OFF
        super.onDestroy()
    }

    // ---- Public API for the overlays ----

    fun wordAt(x: Float, y: Float): WordBox? = snapshotter.findNear(x, y, dp(20f))
        // True while a replayed gesture runs, or just after it ends. The overlay ignores touches then.
    fun replayBusy(): Boolean =
        gestureInFlight || SystemClock.uptimeMillis() - lastReplayEndAt < 100L

        // Called by the overlay when the highlighted word changes
    // Called by the overlay when the highlighted word changes
    fun onWordFeedback() {
        if (!::feedback.isInitialized) return
        if (settings.vibrateOnWord &&
            kotlin.random.Random.nextInt(100) < settings.vibrateChance
        ) {
            feedback.vibrate()
        }
        if (settings.soundOnWord &&
            kotlin.random.Random.nextInt(100) < settings.soundChance
        ) {
            feedback.play(settings.soundType)
        }
    }
    // Called by the overlay when a touch finds no word. Forces a fresh scan, rate-limited.
    fun requestRescan() {
        val now = SystemClock.uptimeMillis()
        if (mode == Mode.ACTIVE && now - lastScanStartAt >= MIN_SCAN_INTERVAL_MS) {
            lastScanStartAt = now
            snapshot()
        }
    }

    fun showHighlight(rect: RectF) {
        drawView?.show(rect)
    }

    fun clearHighlight() {
        drawView?.clear()
    }

    // Tries a real accessibility click first. Falls back to replaying a tap.
    fun performTap(x: Float, y: Float) {
        val s = screenSize()
        val pkg = foregroundPkg
        val list = windows ?: emptyList()
        val clicked = try {
            pkg != null &&
                NodeClickFinder.performClickAt(list, pkg, x, y, s.x.toDouble() * s.y.toDouble())
        } finally {
            list.forEach { it.recycleCompat() }
        }
        if (clicked) {
            scheduleRefresh(300L)
            handler.postDelayed(settleRunnable, 750L)
        } else {
            replayTap(x, y)
        }
    }

    fun replayTap(x: Float, y: Float) {
        val p = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y + 1f)
        }
        dispatchReplay(listOf(p), 50L, 300L)
    }

    fun replayLongPress(x: Float, y: Float) {
        val p = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y + 1f)
        }
        dispatchReplay(
            listOf(p),
            ViewConfiguration.getLongPressTimeout().toLong() + 150L,
            0L,
            pauseAfter = PauseReason.LONG_PRESS
        )
    }

    fun replaySwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        val p = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        dispatchReplay(
            listOf(p),
            (durationMs * 2 / 4).coerceIn(75L, 900L),
            SWIPE_EARLY_REFRESH_MS,
            scheduleSettle = true
        )
    }

    fun replayPinch(path1: Path, path2: Path, durationMs: Long) {
        dispatchReplay(
            listOf(path1, path2),
            durationMs.coerceIn(120L, 900L),
            SWIPE_EARLY_REFRESH_MS,
            scheduleSettle = true
        )
    }

    // ---- Gesture replay ----

    private class PendingReplay(
        val paths: List<Path>,
        val durationMs: Long,
        val refreshAfterMs: Long,
        val pauseAfter: PauseReason?,
        val scheduleSettle: Boolean
    )

    private fun dispatchReplay(
        paths: List<Path>,
        durationMs: Long,
        refreshAfterMs: Long,
        pauseAfter: PauseReason? = null,
        scheduleSettle: Boolean = false
    ) {
        if (mode != Mode.ACTIVE) return
        clearHighlight()
        val req = PendingReplay(paths, durationMs, refreshAfterMs, pauseAfter, scheduleSettle)
        if (gestureInFlight) {
            // Keep only the newest swipe. It runs as soon as the current gesture finishes.
            pendingReplay = req
            return
        }
        startReplay(req)
    }

    private fun startReplay(req: PendingReplay) {
        gestureInFlight = true
        val token = ++replayToken
        setOverlayTouchable(false)

        val launch = Runnable { launchGesture(req, token) }
        val ov = touchOverlay
        if (ov != null) {
            ov.postOnAnimation { handler.postDelayed(launch, 24L) }
        } else {
            handler.postDelayed(launch, 24L)
        }
    }

    private fun launchGesture(req: PendingReplay, token: Int) {
        if (token != replayToken) return

        val gesture = try {
            val builder = GestureDescription.Builder()
            req.paths.forEach {
                builder.addStroke(GestureDescription.StrokeDescription(it, 0L, req.durationMs))
            }
            builder.build()
        } catch (e: IllegalArgumentException) {
            finishReplay(token, 0L, null, false)
            return
        }

        val done: () -> Unit = { finishReplay(token, req.refreshAfterMs, req.pauseAfter, req.scheduleSettle) }

        // Watchdog so gestureInFlight can never stay true if the callback is lost
        val watchdog = Runnable { done() }
        replayWatchdog = watchdog
        handler.postDelayed(watchdog, req.durationMs + 1500L)

        val ok = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = done()
            override fun onCancelled(gestureDescription: GestureDescription?) = done()
        }, null)
        if (!ok) done()
    }

    private fun finishReplay(token: Int, refreshAfterMs: Long, pauseAfter: PauseReason?, scheduleSettle: Boolean) {
        // Ignore late callbacks from an earlier gesture
        if (token != replayToken || !gestureInFlight) return
        gestureInFlight = false
        lastReplayEndAt = SystemClock.uptimeMillis()
        replayWatchdog?.let { handler.removeCallbacks(it) }
        replayWatchdog = null

        val next = pendingReplay
        pendingReplay = null

        if (pauseAfter != null) {
            if (mode == Mode.ACTIVE) pauseFor(pauseAfter)
            return
        }
        if (mode != Mode.ACTIVE) return

        if (refreshAfterMs > 0L) scheduleRefresh(refreshAfterMs)
        if (scheduleSettle) {
            handler.removeCallbacks(settleRunnable)
            handler.postDelayed(settleRunnable, SWIPE_SETTLE_REFRESH_MS)
        }

        if (next != null) {
            // Start the queued swipe now. The overlay stays non-touchable for it.
            startReplay(next)
            return
        }

        // Small delay so the overlay does not catch the tail of the gesture
        handler.postDelayed({
            if (mode == Mode.ACTIVE && !gestureInFlight) setOverlayTouchable(true)
        }, 32L)
    }
    private fun setOverlayTouchable(on: Boolean) {
        val ov = touchOverlay ?: return
        val lp = ov.layoutParams as? WindowManager.LayoutParams ?: return
        val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        lp.flags = if (on) lp.flags and flag.inv() else lp.flags or flag
        safeUpdate(ov, lp)
    }

    // ---- Modes ----

    private fun onButtonClicked() {
        when (mode) {
            Mode.OFF -> setMode(Mode.ACTIVE)
            Mode.ACTIVE -> setMode(Mode.OFF)
            Mode.PAUSED -> setMode(Mode.ACTIVE)
        }
    }

    private fun setMode(next: Mode) {
        mode = next
        handler.removeCallbacks(autoResumeRunnable)
        when (next) {
            Mode.OFF -> {
                cancelPendingWork()
                removeOverlay()
                snapshotter.clear()
                updateHighlightLabel()
                pauseReason = null
            }
            Mode.ACTIVE -> {
                attachOverlay()
                snapshot()
                updateHighlightLabel()
                pauseReason = null
            }
            Mode.PAUSED -> {
                cancelPendingWork()
                removeOverlay()
                snapshotter.clear()
                updateHighlightLabel()
            }
        }
    }

    private fun cancelPendingWork() {
        handler.removeCallbacks(refreshRunnable)
        handler.removeCallbacks(settleRunnable)
        firstPendingRefreshAt = 0L
    }

    private fun pauseFor(reason: PauseReason) {
        pauseReason = reason
        pauseStartAt = SystemClock.uptimeMillis()
        if (reason == PauseReason.ZOOM) {
            pauseIdleDelayMs = ZOOM_IDLE_RESUME_MS
            pauseMaxCapMs = ZOOM_MAX_PAUSE_MS
        } else {
            pauseIdleDelayMs = LONG_PRESS_IDLE_RESUME_MS
            pauseMaxCapMs = LONG_PRESS_MAX_PAUSE_MS
        }
        setMode(Mode.PAUSED)
        handler.postDelayed(autoResumeRunnable, pauseIdleDelayMs)
    }

    // Scrolling or content changes while paused push the resume time back, but never past the cap
    private fun extendAutoResume() {
        if (mode != Mode.PAUSED) return
        val remaining = pauseStartAt + pauseMaxCapMs - SystemClock.uptimeMillis()
        if (remaining <= 0L) return
        handler.removeCallbacks(autoResumeRunnable)
        handler.postDelayed(autoResumeRunnable, minOf(pauseIdleDelayMs, remaining))
    }

    private fun onAutoResumeTick() {
        if (mode != Mode.PAUSED) return
        if (gestureInFlight) {
            handler.postDelayed(autoResumeRunnable, 500L)
            return
        }
        setMode(Mode.ACTIVE)
    }

    // ---- Foreground and system-panel detection ----

    private fun refreshForeground(allowGrace: Boolean = true) {
        val list = windows ?: return
        val blocked = list.any { isBlockingSystemWindow(it) }
        val pkg = if (blocked) null else frontmostAppPackage(list)
        list.forEach { it.recycleCompat() }

        if (!blocked && pkg != null && pkg in settings.readingApps) {
            cancelPendingExit()
            applyForeground(pkg)
            return
        }

        // Nothing found and nothing blocking: this may be a brief window swap while scrolling.
        // Wait once before leaving highlight mode.
        if (pkg == null && !blocked && allowGrace && mode == Mode.ACTIVE) {
            if (pendingExitRunnable == null) {
                val r = Runnable {
                    pendingExitRunnable = null
                    refreshForeground(allowGrace = false)
                }
                pendingExitRunnable = r
                handler.postDelayed(r, EXIT_GRACE_MS)
            }
            return
        }

        // Confirmed exit: system panel, keyboard, or a different app
        cancelPendingExit()
        leaveReading()
    }

    private fun cancelPendingExit() {
        pendingExitRunnable?.let { handler.removeCallbacks(it) }
        pendingExitRunnable = null
    }

    private fun applyForeground(pkg: String) {
        if (pkg != foregroundPkg) {
            foregroundPkg = pkg
            if (mode != Mode.OFF) setMode(Mode.OFF)
        }
        setButtonVisible(true)
    }

    private fun leaveReading() {
        closePanel()
        foregroundPkg = null
        if (mode != Mode.OFF) setMode(Mode.OFF)
        setButtonVisible(false)
    }

    // Notification shade, Quick Settings, brightness panel (large system windows) and keyboard
    private fun isBlockingSystemWindow(w: AccessibilityWindowInfo): Boolean {
        if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return true
        if (w.type != AccessibilityWindowInfo.TYPE_SYSTEM) return false
        val r = Rect()
        w.getBoundsInScreen(r)
        val s = screenSize()
        val area = r.width().toDouble() * r.height().toDouble()
        return area >= 0.25 * s.x.toDouble() * s.y.toDouble()
    }

    private fun frontmostAppPackage(list: List<AccessibilityWindowInfo>): String? {
        val apps = list.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val chosen = apps.firstOrNull { it.isActive || it.isFocused }
            ?: apps.maxByOrNull { it.layer }
            ?: return null
        val root = chosen.root ?: return null
        return try {
            root.packageName?.toString()
        } finally {
            root.recycleCompat()
        }
    }

    private fun setButtonVisible(visible: Boolean) {
        val want = if (visible) View.VISIBLE else View.GONE
        if (button.visibility != want) button.visibility = want
    }

    // ---- Snapshots and refresh scheduling ----

    private fun readingBounds(): Rect {
        val s = screenSize()
        val bars = systemBarRect()
        return Rect(bars.left, bars.top, s.x - bars.right, s.y - bars.bottom)
    }

    private fun snapshot() {
        val pkg = foregroundPkg ?: return
        snapshotter.refreshAsync(pkg, RectF(readingBounds()))
    }

    private fun scheduleRefresh(delayMs: Long) {
        val now = SystemClock.uptimeMillis()
        if (firstPendingRefreshAt == 0L) firstPendingRefreshAt = now
        val deadline = firstPendingRefreshAt + REFRESH_MAX_WAIT_MS
        val wait = minOf(delayMs, (deadline - now).coerceAtLeast(0L))
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, wait)
    }

    private fun runScheduledSnapshot() {
        if (mode != Mode.ACTIVE) {
            firstPendingRefreshAt = 0L
            return
        }
        val now = SystemClock.uptimeMillis()
        val sinceLast = now - lastScanStartAt
        if (sinceLast < MIN_SCAN_INTERVAL_MS) {
            handler.postDelayed(refreshRunnable, MIN_SCAN_INTERVAL_MS - sinceLast)
            return
        }
        firstPendingRefreshAt = 0L
        lastScanStartAt = now
        snapshot()
    }

    // ---- Button ----

    private fun createButton() {
        button = TextView(this).apply {
            text = "‹"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(dp(12f), dp(12f), 0f, 0f, 0f, 0f, dp(12f), dp(12f))
                setColor(0xCC1D1A15.toInt())
            }
            contentDescription = "Highlight menu"
            visibility = View.GONE
            setOnTouchListener(dragListener())
        }

        buttonLp = WindowManager.LayoutParams(
            dp(22f).toInt(),
            dp(64f).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
        }

        // The tab always sits on the right edge, so only its vertical position is saved
        val s = screenSize()
        val saved = settings.buttonPosDp
        buttonLp.x = 0
        buttonLp.y = saved?.let { dp(it.second).toInt() } ?: (s.y / 3)
        clampButton()
        buildPanel()
        addButton()
    }

    private fun dragListener(): View.OnTouchListener {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downY = 0f
        var startY = 0
        var dragging = false
        return View.OnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY
                    startY = buttonLp.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (!dragging && Math.abs(dy) > slop) dragging = true
                    if (dragging) {
                        buttonLp.y = startY + dy.toInt()
                        clampButton()
                        safeUpdate(button, buttonLp)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        settings.buttonPosDp = Pair(0f, buttonLp.y / density())
                    } else {
                        openPanel()
                    }
                }
            }
            true
        }
    }

    private fun clampButton() {
        val s = screenSize()
        val w = if (button.width > 0) button.width else dp(120f).toInt()
        val h = if (button.height > 0) button.height else dp(44f).toInt()
        buttonLp.x = buttonLp.x.coerceIn(0, maxOf(0, s.x - w))
        buttonLp.y = buttonLp.y.coerceIn(0, maxOf(0, s.y - h))
    }

    private fun addButton() {
        buttonAttached = safeAdd(button, buttonLp)
    }

    private fun removeButton() {
        if (buttonAttached) {
            safeRemove(button)
            buttonAttached = false
        }
    }


        // ---- Side tab menu ----

    private lateinit var panel: LinearLayout
    private lateinit var panelHighlight: TextView
    private lateinit var panelScrim: View
    private var panelOpen = false

    private fun buildPanel() {
        panelHighlight = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.toggle_bg)
            setPadding(dp(18f).toInt(), dp(10f).toInt(), dp(18f).toInt(), dp(10f).toInt())
            minimumHeight = dp(44f).toInt()
            setOnClickListener {
                onButtonClicked()
                closePanel()
            }
        }
        val settingsItem = TextView(this).apply {
            text = "Settings"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.toggle_bg)
            setPadding(dp(18f).toInt(), dp(10f).toInt(), dp(18f).toInt(), dp(10f).toInt())
            minimumHeight = dp(44f).toInt()
            setOnClickListener { openSettings() }
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4f).toInt(), dp(4f).toInt(), dp(4f).toInt(), dp(4f).toInt())
            addView(panelHighlight)
            addView(
                settingsItem,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6f).toInt() }
            )
        }
        // Any tap outside the menu closes it. That tap is not passed to the app.
        panelScrim = View(this).apply {
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_UP) closePanel()
                true
            }
        }
        updateHighlightLabel()
    }

    private fun updateHighlightLabel() {
        if (!::panelHighlight.isInitialized) return
        panelHighlight.text = when (mode) {
            Mode.OFF -> "Highlight"
            Mode.ACTIVE -> "Highlight: on"
            Mode.PAUSED -> "Resume highlight"
        }
    }

    private fun openPanel() {
        if (panelOpen || foregroundPkg == null) return
        panelOpen = true
        updateHighlightLabel()
        button.visibility = View.GONE
        val s = screenSize()
        val top = buttonLp.y.coerceIn(0, maxOf(0, s.y - dp(140f).toInt()))
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            this.y = top
        }
        // Scrim goes in first so the menu sits on top of it
        if (!safeAdd(panelScrim, fullScreenParams()) || !safeAdd(panel, lp)) {
            closePanel()
        }
    }

    private fun closePanel() {
        if (!panelOpen) return
        panelOpen = false
        safeRemove(panel)
        safeRemove(panelScrim)
        if (foregroundPkg != null) button.visibility = View.VISIBLE
    }

    private fun openSettings() {
        closePanel()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun fullScreenParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

    // ---- Overlays ----

    private fun attachOverlay() {
        if (drawView != null || touchOverlay != null) return
        // Remove the button first so it is re-added on top of both overlays
        if (buttonAttached) {
            safeRemove(button)
            buttonAttached = false
        }
        val dv = HighlightDrawView(this)
        val ov = HighlightOverlay(this)
        if (safeAdd(dv, drawOverlayParams())) drawView = dv
        if (safeAdd(ov, touchOverlayParams())) touchOverlay = ov
        addButton()
    }

    private fun removeOverlay() {
        touchOverlay?.let { safeRemove(it) }
        drawView?.let { safeRemove(it) }
        touchOverlay = null
        drawView = null
    }

    // Full reading width. Never touchable, so words near the screen edge are drawn in full.
    private fun drawOverlayParams(): WindowManager.LayoutParams {
        val r = readingBounds()
        return WindowManager.LayoutParams(
            r.width(),
            r.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = r.left
            y = r.top
        }
    }

    // Inset from the screen edges so gesture-back and edge controls are not swallowed
    private fun touchOverlayParams(): WindowManager.LayoutParams {
        val s = screenSize()
        val bars = systemBarRect()
        val gestures = gestureRect()
        val edge = dp(20f).toInt()
        val left = maxOf(bars.left, gestures.left, edge)
        val right = maxOf(bars.right, gestures.right, edge)
        val top = bars.top
        val bottom = bars.bottom
        return WindowManager.LayoutParams(
            s.x - left - right,
            s.y - top - bottom,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = left
            y = top
        }
    }

    // ---- Window metrics ----

    private fun screenSize(): Point =
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Point(b.width(), b.height())
        } else {
            val dm = resources.displayMetrics
            Point(dm.widthPixels, dm.heightPixels)
        }

    private fun systemBarRect(): Rect =
        if (Build.VERSION.SDK_INT >= 30) {
            val i = wm.currentWindowMetrics.windowInsets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            Rect(i.left, i.top, i.right, i.bottom)
        } else {
            Rect(0, legacyDimen("status_bar_height"), 0, legacyDimen("navigation_bar_height"))
        }

    private fun gestureRect(): Rect =
        if (Build.VERSION.SDK_INT >= 30) {
            val i = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.systemGestures())
            Rect(i.left, 0, i.right, 0)
        } else {
            Rect()
        }

    private fun legacyDimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    // ---- Preferences ----

    private fun onPrefChanged(key: String?) {
        when (key) {
            SettingsStore.KEY_APPS -> refreshForeground()
            SettingsStore.KEY_STYLE,
            SettingsStore.KEY_COLOR,
            SettingsStore.KEY_RANDOMIZER -> {
                renderer.reload()
                drawView?.invalidate()
            }
        }
    }

    // ---- Safe WindowManager helpers ----

    private fun safeAdd(v: View, lp: WindowManager.LayoutParams): Boolean =
        try {
            wm.addView(v, lp)
            true
        } catch (e: IllegalArgumentException) {
            false
        }

    private fun safeRemove(v: View) {
        try {
            wm.removeView(v)
        } catch (e: IllegalArgumentException) {
            // Already removed
        }
    }

    private fun safeUpdate(v: View, lp: WindowManager.LayoutParams) {
        try {
            wm.updateViewLayout(v, lp)
        } catch (e: IllegalArgumentException) {
            // Not attached
        }
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private fun density(): Float = resources.displayMetrics.density
}
