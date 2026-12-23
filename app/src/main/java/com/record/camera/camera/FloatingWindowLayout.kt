package com.record.camera.camera

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/**
 * WindowManager geometry, safe-area insets, edge snapping, and position persistence
 * for [FloatingCameraService].
 */
internal class FloatingWindowLayout(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefs: FloatingCameraPrefs
) {
    private var snapAnimator: ValueAnimator? = null

    private val density: Float get() = context.resources.displayMetrics.density
    fun dp(value: Float): Int = (value * density + 0.5f).toInt()

    fun panelWidthPx(isLargePanel: Boolean): Int =
        dp(if (isLargePanel) PANEL_LARGE_W_DP else PANEL_COMPACT_W_DP)

    fun panelHeightPx(isLargePanel: Boolean): Int =
        dp(if (isLargePanel) PANEL_LARGE_H_DP else PANEL_COMPACT_H_DP)

    fun dockedWidthPx(isStealthMode: Boolean): Int =
        dp(if (isStealthMode) STEALTH_TAB_W_DP else STANDARD_TAB_W_DP)

    fun dockedHeightPx(isStealthMode: Boolean): Int =
        dp(if (isStealthMode) STEALTH_TAB_H_DP else STANDARD_TAB_H_DP)

    fun dockMenuWidthPx(): Int = dp(FloatingDockMenuView.WINDOW_WIDTH_DP)

    fun dockMenuHeightPx(hasLiveStatus: Boolean = false): Int =
        dp(
            if (hasLiveStatus) {
                FloatingDockMenuView.WINDOW_HEIGHT_LIVE_DP
            } else {
                FloatingDockMenuView.WINDOW_HEIGHT_IDLE_DP
            }
        )

    fun setWatchOutsideTouch(lp: WindowManager.LayoutParams, enabled: Boolean) {
        lp.flags = if (enabled) {
            lp.flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            lp.flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
        }
    }

    fun createWindowParams(isStealthMode: Boolean): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            dockedWidthPx(isStealthMode),
            dockedHeightPx(isStealthMode),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "VelumFloatingCamera"
        }
    }

    fun physicalRect(): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Rect(windowManager.currentWindowMetrics.bounds)
        }
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    fun safeRect(): Rect {
        val bounds = physicalRect()
        val insets: Rect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val barInsets = windowManager.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
            Rect(barInsets.left, barInsets.top, barInsets.right, barInsets.bottom)
        } else {
            Rect(0, dp(24f), 0, dp(48f))
        }
        val margin = dp(6f)
        return Rect(
            bounds.left + insets.left + margin,
            bounds.top + insets.top + margin,
            bounds.right - insets.right - margin,
            bounds.bottom - insets.bottom - margin
        )
    }

    fun applyExpandedParams(
        lp: WindowManager.LayoutParams,
        dockSide: Int,
        isLargePanel: Boolean,
        centerY: Int? = null
    ) {
        val safe = safeRect()
        val w = panelWidthPx(isLargePanel)
        val h = panelHeightPx(isLargePanel)
        val center = centerY ?: if (lp.height > 0) lp.y + lp.height / 2 else safe.centerY()
        lp.width = w
        lp.height = h
        lp.x = if (dockSide == FloatingCameraPrefs.SIDE_LEFT) {
            safe.left
        } else {
            (safe.right - w).coerceAtLeast(safe.left)
        }
        lp.y = (center - h / 2).coerceIn(safe.top, (safe.bottom - h).coerceAtLeast(safe.top))
    }

    fun applyDockedParams(
        lp: WindowManager.LayoutParams,
        dockSide: Int,
        isStealthMode: Boolean,
        centerY: Int?
    ) {
        val physical = physicalRect()
        val w = dockedWidthPx(isStealthMode)
        val h = dockedHeightPx(isStealthMode)
        val center = centerY ?: (lp.y + lp.height / 2)
        lp.width = w
        lp.height = h
        lp.x = if (dockSide == FloatingCameraPrefs.SIDE_LEFT) {
            physical.left
        } else {
            physical.right - w
        }
        lp.y = center - h / 2
        clampDockedY(lp, isStealthMode)
    }

    fun applyDockMenuParams(
        lp: WindowManager.LayoutParams,
        dockSide: Int,
        centerY: Int?,
        hasLiveStatus: Boolean
    ) {
        val physical = physicalRect()
        val center = centerY ?: (lp.y + lp.height / 2)
        val w = dockMenuWidthPx()
        val h = dockMenuHeightPx(hasLiveStatus)
        lp.width = w
        lp.height = h
        lp.x = if (dockSide == FloatingCameraPrefs.SIDE_LEFT) physical.left else physical.right - w
        lp.y = center - h / 2
        clampDockMenuY(lp, hasLiveStatus)
    }

    fun clampDockMenuY(lp: WindowManager.LayoutParams, hasLiveStatus: Boolean = false) {
        val safe = safeRect()
        lp.y = lp.y.coerceIn(safe.top, (safe.bottom - dockMenuHeightPx(hasLiveStatus)).coerceAtLeast(safe.top))
    }

    fun clampDockedY(lp: WindowManager.LayoutParams, isStealthMode: Boolean) {
        val safe = safeRect()
        val h = dockedHeightPx(isStealthMode)
        lp.y = lp.y.coerceIn(safe.top, (safe.bottom - h).coerceAtLeast(safe.top))
    }

    fun clampPanel(lp: WindowManager.LayoutParams, isLargePanel: Boolean) {
        val safe = safeRect()
        val w = panelWidthPx(isLargePanel)
        val h = panelHeightPx(isLargePanel)
        lp.x = lp.x.coerceIn(safe.left, (safe.right - w).coerceAtLeast(safe.left))
        lp.y = lp.y.coerceIn(safe.top, (safe.bottom - h).coerceAtLeast(safe.top))
    }

    fun offscreenAmount(lp: WindowManager.LayoutParams, isLargePanel: Boolean): Int {
        val safe = safeRect()
        val w = panelWidthPx(isLargePanel)
        val hiddenLeft = (safe.left - lp.x).coerceAtLeast(0)
        val hiddenRight = (lp.x + w - safe.right).coerceAtLeast(0)
        return maxOf(hiddenLeft, hiddenRight)
    }

    fun saveDockYFraction(lp: WindowManager.LayoutParams, isStealthMode: Boolean) {
        saveDockYFractionFromCenter(lp.y + dockedHeightPx(isStealthMode) / 2)
    }

    fun saveExpandedYFraction(lp: WindowManager.LayoutParams, isLargePanel: Boolean) {
        saveDockYFractionFromCenter(lp.y + panelHeightPx(isLargePanel) / 2)
    }

    fun saveDockYFractionFromCenter(centerY: Int) {
        val safe = safeRect()
        val h = safe.height().coerceAtLeast(1)
        prefs.dockYFraction = ((centerY - safe.top).toFloat() / h).coerceIn(0.08f, 0.88f)
    }

    fun animateWindowX(
        lp: WindowManager.LayoutParams,
        targetX: Int,
        canContinue: () -> Boolean,
        onUpdate: () -> Unit
    ) {
        snapAnimator?.cancel()
        val startX = lp.x
        if (startX == targetX) return
        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 160L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                if (!canContinue()) {
                    anim.cancel()
                    return@addUpdateListener
                }
                lp.x = anim.animatedValue as Int
                onUpdate()
            }
            start()
        }
    }

    fun cancelAnimations() {
        snapAnimator?.cancel()
        snapAnimator = null
    }

    fun updateGestureExclusion(tab: View?, expanded: Boolean) {
        val view = tab ?: return
        if (!expanded && view.width > 0 && view.height > 0) {
            view.systemGestureExclusionRects = listOf(Rect(0, 0, view.width, view.height))
        } else {
            view.systemGestureExclusionRects = emptyList()
        }
    }

    companion object {
        const val FLICK_DOCK_RATIO = 0.32f

        private const val PANEL_COMPACT_W_DP = 212f
        private const val PANEL_COMPACT_H_DP = 358f
        private const val PANEL_LARGE_W_DP = 258f
        private const val PANEL_LARGE_H_DP = 442f

        private const val STEALTH_TAB_W_DP = 32f
        private const val STEALTH_TAB_H_DP = 112f
        private const val STANDARD_TAB_W_DP = 42f
        private const val STANDARD_TAB_H_DP = 76f
    }
}
