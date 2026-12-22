package com.record.camera.camera

import android.annotation.SuppressLint
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

/**
 * Self-contained touch gesture controllers for [FloatingCameraService]:
 * 1. Docked edge tab (inward swipe expand, vertical drag, tap/double-tap, long-press)
 * 2. Expanded panel drag & flick-off-edge to dock (plus tap-to-focus on preview)
 * 3. Expanded shutter button (tap vs hold-to-burst)
 */
internal object FloatingTouchControllers {

    interface CancellableGesture {
        fun cancelPending()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachTabGestures(
        tab: View,
        handler: Handler,
        touchSlopPx: Int,
        swipeExpandPx: Int,
        layoutParamsProvider: () -> WindowManager.LayoutParams?,
        isStealthModeProvider: () -> Boolean,
        dockSideProvider: () -> Int,
        onTouchDown: () -> Unit,
        onTouchFeedbackReset: () -> Unit,
        onInwardSwipeExpand: () -> Unit,
        onVerticalDrag: (lp: WindowManager.LayoutParams, newY: Int) -> Unit,
        onVerticalDragEnded: (lp: WindowManager.LayoutParams) -> Unit,
        onLongPressTriggered: () -> Unit,
        onLongPressReleased: () -> Unit,
        onSingleTapBlindCapture: () -> Unit,
        onStandardTapExpand: () -> Unit,
        onCancelled: (wasLongPress: Boolean) -> Unit
    ): CancellableGesture {
        var downRawX = 0f
        var downRawY = 0f
        var startY = 0
        var dragging = false
        var expandedBySwipe = false
        var longPressTriggered = false
        var pendingLongPress: Runnable? = null

        fun cancelLongPress() {
            pendingLongPress?.let { handler.removeCallbacks(it) }
            pendingLongPress = null
        }

        tab.setOnTouchListener { _, event ->
            val lp = layoutParamsProvider() ?: return@setOnTouchListener false
            val stealth = isStealthModeProvider()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    onTouchDown()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startY = lp.y
                    dragging = false
                    expandedBySwipe = false
                    longPressTriggered = false

                    cancelLongPress()
                    val delay = if (stealth) STEALTH_LONG_PRESS_MS else STANDARD_LONG_PRESS_MS
                    val runnable = Runnable {
                        longPressTriggered = true
                        onLongPressTriggered()
                    }
                    pendingLongPress = runnable
                    handler.postDelayed(runnable, delay)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (longPressTriggered || expandedBySwipe) return@setOnTouchListener true
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY

                    val isLeft = dockSideProvider() == FloatingCameraPrefs.SIDE_LEFT
                    val pulledInward = if (isLeft) dx > swipeExpandPx else dx < -swipeExpandPx
                    if (!dragging && pulledInward && abs(dx) > abs(dy) * 1.25f) {
                        cancelLongPress()
                        expandedBySwipe = true
                        onTouchFeedbackReset()
                        onInwardSwipeExpand()
                        return@setOnTouchListener true
                    }

                    if (!dragging && (abs(dy) > touchSlopPx || abs(dx) > touchSlopPx)) {
                        cancelLongPress()
                        if (abs(dy) >= abs(dx) * 0.7f) {
                            dragging = true
                        }
                    }

                    if (dragging) {
                        onVerticalDrag(lp, startY + dy.toInt())
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    cancelLongPress()
                    onTouchFeedbackReset()

                    when {
                        expandedBySwipe -> expandedBySwipe = false
                        dragging -> onVerticalDragEnded(lp)
                        longPressTriggered -> onLongPressReleased()
                        stealth -> {
                            onSingleTapBlindCapture()
                        }
                        else -> onStandardTapExpand()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    cancelLongPress()
                    onTouchFeedbackReset()
                    onCancelled(longPressTriggered)
                    true
                }

                else -> false
            }
        }

        return object : CancellableGesture {
            override fun cancelPending() {
                cancelLongPress()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachPanelDrag(
        handle: View,
        touchSlopPx: Int,
        allowTapToFocus: Boolean,
        layoutParamsProvider: () -> WindowManager.LayoutParams?,
        onDown: () -> Unit,
        onMove: (lp: WindowManager.LayoutParams, newX: Int, newY: Int) -> Unit,
        onReleased: (lp: WindowManager.LayoutParams) -> Unit,
        onTapPreview: (x: Float, y: Float) -> Unit,
        onInteractionEnd: () -> Unit
    ) {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        handle.setOnTouchListener { _, event ->
            val lp = layoutParamsProvider() ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    onDown()
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startRawX
                    val dy = event.rawY - startRawY
                    if (!moved && (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx)) {
                        moved = true
                    }
                    if (moved) {
                        onMove(lp, startX + dx.toInt(), startY + dy.toInt())
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        onReleased(lp)
                    } else if (allowTapToFocus) {
                        onTapPreview(event.x, event.y)
                    }
                    onInteractionEnd()
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (moved) {
                        onReleased(lp)
                    }
                    true
                }

                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachShutterGestures(
        shutter: View,
        handler: Handler,
        canStartBurst: () -> Boolean,
        onPressDown: () -> Unit,
        onBurstHoldTriggered: () -> Unit,
        onBurstHoldReleased: () -> Unit,
        onSingleTap: () -> Unit,
        onInteractionEnd: () -> Unit
    ): CancellableGesture {
        var burstHoldArmed = false
        var burstStartedByHold = false

        val burstHoldRunnable = Runnable {
            if (!burstHoldArmed) return@Runnable
            if (canStartBurst()) {
                burstHoldArmed = false
                burstStartedByHold = true
                onBurstHoldTriggered()
            }
        }

        shutter.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    burstHoldArmed = true
                    burstStartedByHold = false
                    shutter.animate().scaleX(0.92f).scaleY(0.92f).setDuration(75).start()
                    onPressDown()
                    handler.postDelayed(burstHoldRunnable, BURST_HOLD_MS)
                    true
                }

                MotionEvent.ACTION_UP -> {
                    shutter.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    burstHoldArmed = false
                    handler.removeCallbacks(burstHoldRunnable)
                    if (burstStartedByHold) {
                        onBurstHoldReleased()
                    } else {
                        onSingleTap()
                    }
                    burstStartedByHold = false
                    onInteractionEnd()
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    shutter.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    burstHoldArmed = false
                    handler.removeCallbacks(burstHoldRunnable)
                    if (burstStartedByHold) {
                        onBurstHoldReleased()
                    }
                    burstStartedByHold = false
                    true
                }

                else -> true
            }
        }

        return object : CancellableGesture {
            override fun cancelPending() {
                burstHoldArmed = false
                burstStartedByHold = false
                handler.removeCallbacks(burstHoldRunnable)
            }
        }
    }

    private const val BURST_HOLD_MS = 300L
    private const val STEALTH_LONG_PRESS_MS = 320L
    private const val STANDARD_LONG_PRESS_MS = 420L
}
