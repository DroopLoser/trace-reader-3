package com.example.tracereader

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

object NodeClickFinder {

    private class Target(val x: Int, val y: Int, val maxArea: Double)

    // Clicks the deepest clickable node under (x, y) in the frontmost window of [pkg].
    // The caller owns [windows] and recycles them.
    fun performClickAt(
        windows: List<AccessibilityWindowInfo>,
        pkg: String,
        x: Float,
        y: Float,
        screenArea: Double
    ): Boolean {
        val window = frontmostWindow(windows, pkg) ?: return false
        val root = window.root ?: return false
        val target = Target(x.toInt(), y.toInt(), screenArea * 0.35)
        val node = find(root, target) ?: return false
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        node.recycleCompat()
        return ok
    }

    private fun frontmostWindow(windows: List<AccessibilityWindowInfo>, pkg: String): AccessibilityWindowInfo? {
        var best: AccessibilityWindowInfo? = null
        var bestRank = Int.MIN_VALUE
        for (w in windows) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = w.root ?: continue
            val matches = try {
                root.packageName?.toString() == pkg
            } finally {
                root.recycleCompat()
            }
            if (!matches) continue
            val rank = (if (w.isActive || w.isFocused) 100_000 else 0) + w.layer
            if (rank > bestRank) {
                best = w
                bestRank = rank
            }
        }
        return best
    }

    // Consumes [node]: it either returns it (or a descendant) to the caller, or recycles it.
    private fun find(node: AccessibilityNodeInfo, t: Target): AccessibilityNodeInfo? {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!node.isVisibleToUser || !rect.contains(t.x, t.y)) {
            node.recycleCompat()
            return null
        }
        // Children first, so the deepest clickable node wins
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val deeper = find(child, t)
            if (deeper != null) {
                node.recycleCompat()
                return deeper
            }
        }
        return if (isClickTarget(node, rect, t)) {
            node
        } else {
            node.recycleCompat()
            null
        }
    }

    private fun isClickTarget(node: AccessibilityNodeInfo, rect: Rect, t: Target): Boolean {
        val clickable = node.isClickable ||
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
        if (!clickable || node.isScrollable) return false
        val area = rect.width().toDouble() * rect.height().toDouble()
        return area > 0.0 && area <= t.maxArea
    }
}
