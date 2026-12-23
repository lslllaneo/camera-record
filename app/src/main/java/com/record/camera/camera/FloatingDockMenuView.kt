package com.record.camera.camera

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.CameraSelector
import com.record.camera.R
import com.record.camera.ui.theme.VelumViewColors
import com.record.camera.util.Formatters
import kotlin.math.abs

/**
 * Compact, single-column floating icon rail shown when swiping inward from the docked edge tab.
 *
 * Features:
 * - Crisp rounded vector icons + direct active-state labels (no blind "Mode / Lens" labels)
 * - 3-dot indicator and semantic Velum accent tint for Photo / Video / Audio
 * - Dynamic live telemetry pill (recording/audio timer, pause state, burst count, or transient cue)
 * - Parent-level outward swipe-to-dismiss without breaking button press feedback
 */
internal class FloatingDockMenuView(
    private val context: Context,
    private val onCycleMode: () -> Unit,
    private val onSwitchLens: () -> Unit,
    private val onOpenPanel: () -> Unit
) {
    private val density: Float get() = context.resources.displayMetrics.density
    private fun dp(value: Float): Int = (value * density + 0.5f).toInt()
    private val touchSlopPx: Int = ViewConfiguration.get(context).scaledTouchSlop.coerceAtLeast(dp(6f))

    private var dockSideIsLeft: () -> Boolean = { false }
    private var onSwipeDismiss: () -> Unit = {}

    val rootView: FrameLayout
    private val railContainer: SwipeDismissRailLayout

    // Live telemetry pill (shown only when actively recording / bursting / transient feedback)
    private val statusPill: LinearLayout
    private val statusDot: View
    private val statusText: TextView
    private var statusDotPulse: ObjectAnimator? = null

    // Mode tile
    private val modeTile: LinearLayout
    private val modeIcon: ImageView
    private val modeLabel: TextView
    private val modeDots: List<View>

    // Lens tile
    private val lensTile: LinearLayout
    private val lensIcon: ImageView
    private val lensLabel: TextView

    // Window tile
    private val windowTile: LinearLayout
    private val windowIcon: ImageView
    private val windowLabel: TextView

    private var lastMode: CaptureMode? = null
    private var lastLensFacing: Int? = null
    private var lastShowingLiveStatus: Boolean = false
    private var currentLensRotation: Float = 0f

    val isShowingLiveStatus: Boolean get() = lastShowingLiveStatus

    init {
        rootView = FrameLayout(context).apply {
            visibility = View.GONE
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        railContainer = SwipeDismissRailLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(5f), dp(6f), dp(5f), dp(6f))
            elevation = dp(8f).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20f).toFloat()
                setColor(VelumViewColors.DARK_RAIL_BG)
                setStroke(dp(1f).coerceAtLeast(1), VelumViewColors.DARK_RAIL_STROKE)
            }
            layoutParams = FrameLayout.LayoutParams(
                dp(RAIL_CARD_W_DP),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.END
            ).apply {
                setMargins(dp(INNER_MARGIN_DP), dp(VERTICAL_MARGIN_DP), dp(EDGE_MARGIN_DP), dp(VERTICAL_MARGIN_DP))
            }
        }

        // --- Live telemetry header (collapsed when idle) ---------------------
        statusPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(4f), 0, dp(4f), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(STATUS_PILL_H_DP)
            ).apply {
                bottomMargin = dp(STATUS_PILL_BOTTOM_GAP_DP)
            }
        }
        statusDot = View(context).apply {
            background = dotDrawable(VelumViewColors.CRIMSON)
            layoutParams = LinearLayout.LayoutParams(dp(5f), dp(5f)).apply {
                marginEnd = dp(3f)
            }
        }
        statusText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9.5f)
            typeface = Typeface.DEFAULT_BOLD
            fontFeatureSettings = "tnum"
            setTextColor(VelumViewColors.DARK_TEXT)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        statusPill.addView(statusDot)
        statusPill.addView(statusText)
        railContainer.addView(statusPill)

        // --- Tile 1: Mode (Photo / Video / Audio) ----------------------------
        modeTile = buildTileContainer(heightDp = MODE_TILE_H_DP, contentDesc = "切换拍摄模式") {
            onCycleMode()
        }
        modeIcon = buildTileIcon(R.drawable.ic_float_mode_photo, sizeDp = 20f)
        modeLabel = buildTileLabel("拍照")
        val dotsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(4f)
            ).apply {
                topMargin = dp(3.5f)
            }
        }
        modeDots = List(3) { idx ->
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(3f), dp(3f)).apply {
                    if (idx > 0) marginStart = dp(3f)
                }
            }.also { dotsRow.addView(it) }
        }
        modeTile.addView(modeIcon)
        modeTile.addView(modeLabel)
        modeTile.addView(dotsRow)
        railContainer.addView(modeTile)

        // --- Tile 2: Lens (Back / Front) -------------------------------------
        lensTile = buildTileContainer(heightDp = LENS_TILE_H_DP, contentDesc = "切换前后摄像头") {
            onSwitchLens()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(TILE_GAP_DP)
            background = tileBackground(NEUTRAL_TILE_BG, NEUTRAL_TILE_STROKE)
        }
        lensIcon = buildTileIcon(R.drawable.ic_float_flip, sizeDp = 19f)
        lensLabel = buildTileLabel("后摄")
        lensTile.addView(lensIcon)
        lensTile.addView(lensLabel)
        railContainer.addView(lensTile)

        // --- Subtle divider separating state settings from window action -----
        val divider = View(context).apply {
            setBackgroundColor(DIVIDER_COLOR)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                1
            ).apply {
                setMargins(dp(8f), dp(DIVIDER_MARGIN_DP), dp(8f), dp(DIVIDER_MARGIN_DP))
            }
        }
        railContainer.addView(divider)

        // --- Tile 3: Open expanded preview panel -----------------------------
        windowTile = buildTileContainer(heightDp = WINDOW_TILE_H_DP, contentDesc = "展开取景窗口") {
            onOpenPanel()
        }.apply {
            background = tileBackground(NEUTRAL_TILE_BG, NEUTRAL_TILE_STROKE)
        }
        windowIcon = buildTileIcon(R.drawable.ic_float_window, sizeDp = 19f)
        windowLabel = buildTileLabel("取景")
        windowTile.addView(windowIcon)
        windowTile.addView(windowLabel)
        railContainer.addView(windowTile)

        rootView.addView(railContainer)
    }

    fun setSideProvider(provider: () -> Boolean) {
        dockSideIsLeft = provider
    }

    fun setSwipeDismissHandler(handler: () -> Unit) {
        onSwipeDismiss = handler
    }

    fun applyDockSide(isLeft: Boolean) {
        val lp = railContainer.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.gravity = Gravity.CENTER_VERTICAL or if (isLeft) Gravity.START else Gravity.END
        if (isLeft) {
            lp.setMargins(dp(EDGE_MARGIN_DP), dp(VERTICAL_MARGIN_DP), dp(INNER_MARGIN_DP), dp(VERTICAL_MARGIN_DP))
        } else {
            lp.setMargins(dp(INNER_MARGIN_DP), dp(VERTICAL_MARGIN_DP), dp(EDGE_MARGIN_DP), dp(VERTICAL_MARGIN_DP))
        }
        railContainer.layoutParams = lp
    }

    fun animateIn(isLeft: Boolean) {
        railContainer.animate().cancel()
        val slideOffset = dp(12f).toFloat() * if (isLeft) -1f else 1f
        railContainer.translationX = slideOffset
        railContainer.alpha = 0f
        railContainer.scaleX = 0.92f
        railContainer.scaleY = 0.92f
        railContainer.animate()
            .translationX(0f)
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    fun animateOut(isLeft: Boolean, onEnd: () -> Unit) {
        stopStatusPulse()
        railContainer.animate().cancel()
        val slideOffset = dp(20f).toFloat() * if (isLeft) -1f else 1f
        railContainer.animate()
            .translationX(slideOffset)
            .alpha(0f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(130L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                railContainer.translationX = 0f
                railContainer.scaleX = 1f
                railContainer.scaleY = 1f
                railContainer.alpha = 1f
                onEnd()
            }
            .start()
    }

    fun cancelAnimations() {
        stopStatusPulse()
        railContainer.animate().cancel()
        lensIcon.animate().cancel()
        modeIcon.animate().cancel()
    }

    /**
     * Renders the rail from live camera + audio state.
     * Returns true if the live telemetry header visibility changed (caller should update window height).
     */
    fun render(
        cameraState: CameraSessionState,
        audioState: AudioRecordingState,
        isBursting: Boolean,
        burstCount: Int,
        transientStatus: String?
    ): Boolean {
        val videoRecording = cameraState.isRecording || cameraState.isStartingRecording
        val audioRecording = audioState.isRecording || audioState.isStarting
        val captureLocked = videoRecording || isBursting
        val mode = cameraState.captureMode

        // 1. Live telemetry header
        val showLiveStatus = renderLiveStatus(
            cameraState = cameraState,
            audioState = audioState,
            isBursting = isBursting,
            burstCount = burstCount,
            transientStatus = transientStatus
        )
        val heightChanged = showLiveStatus != lastShowingLiveStatus
        lastShowingLiveStatus = showLiveStatus

        // 2. Mode tile
        val modeAccent: Int
        val modeSoftBg: Int
        val modeStroke: Int
        val modeIconRes: Int
        val modeText: String
        val activeDotIndex: Int

        when (mode) {
            CaptureMode.PHOTO -> {
                modeAccent = VelumViewColors.AMBER
                modeSoftBg = VelumViewColors.AMBER_SOFT
                modeStroke = AMBER_TILE_STROKE
                modeIconRes = R.drawable.ic_float_mode_photo
                modeText = "拍照"
                activeDotIndex = 0
            }
            CaptureMode.VIDEO -> {
                modeAccent = VelumViewColors.CRIMSON
                modeSoftBg = VelumViewColors.CRIMSON_SOFT
                modeStroke = CRIMSON_TILE_STROKE
                modeIconRes = R.drawable.ic_float_mode_video
                modeText = "录像"
                activeDotIndex = 1
            }
            CaptureMode.AUDIO -> {
                val activeAudioRec = audioRecording
                modeAccent = if (activeAudioRec) VelumViewColors.CRIMSON else VelumViewColors.EMERALD
                modeSoftBg = if (activeAudioRec) VelumViewColors.CRIMSON_SOFT else VelumViewColors.EMERALD_SOFT
                modeStroke = if (activeAudioRec) CRIMSON_TILE_STROKE else EMERALD_TILE_STROKE
                modeIconRes = R.drawable.ic_float_mode_audio
                modeText = "录音"
                activeDotIndex = 2
            }
        }

        if (lastMode != null && lastMode != mode) {
            modeIcon.animate().cancel()
            modeIcon.scaleX = 0.8f
            modeIcon.scaleY = 0.8f
            modeIcon.animate().scaleX(1f).scaleY(1f).setDuration(150L).setInterpolator(DecelerateInterpolator()).start()
        }
        lastMode = mode

        modeIcon.setImageResource(modeIconRes)
        modeIcon.imageTintList = ColorStateList.valueOf(modeAccent)
        modeLabel.text = modeText
        modeTile.background = tileBackground(modeSoftBg, modeStroke)
        modeTile.alpha = if (captureLocked) 0.48f else 1f
        modeTile.contentDescription = "当前模式：$modeText，点按切换"

        modeDots.forEachIndexed { idx, dot ->
            val isSelected = idx == activeDotIndex
            val targetW = dp(if (isSelected) 9f else 3f)
            val lp = dot.layoutParams as LinearLayout.LayoutParams
            if (lp.width != targetW) {
                lp.width = targetW
                dot.layoutParams = lp
            }
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(1.5f).toFloat()
                setColor(if (isSelected) modeAccent else DOT_INACTIVE_COLOR)
            }
        }

        // 3. Lens tile
        val isFront = cameraState.lensFacing == CameraSelector.LENS_FACING_FRONT
        if (lastLensFacing != null && lastLensFacing != cameraState.lensFacing) {
            currentLensRotation = (currentLensRotation + 180f) % 360f
            lensIcon.animate()
                .rotation(currentLensRotation)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
        lastLensFacing = cameraState.lensFacing

        val lensDisabled = mode == CaptureMode.AUDIO || captureLocked
        lensLabel.text = if (isFront) "前摄" else "后摄"
        lensIcon.imageTintList = ColorStateList.valueOf(
            if (isFront && !lensDisabled) VelumViewColors.AMBER else VelumViewColors.DARK_TEXT
        )
        lensTile.alpha = if (lensDisabled) 0.34f else 1f
        lensTile.contentDescription = if (isFront) "当前前摄，点按切换后摄" else "当前后摄，点按切换前摄"

        return heightChanged
    }

    private fun renderLiveStatus(
        cameraState: CameraSessionState,
        audioState: AudioRecordingState,
        isBursting: Boolean,
        burstCount: Int,
        transientStatus: String?
    ): Boolean {
        val visible: Boolean
        var showDot = true
        var pulseDot = false
        var dotColor = VelumViewColors.CRIMSON
        var pillBg = VelumViewColors.CRIMSON_SOFT
        var textColor = VelumViewColors.DARK_TEXT
        var label = ""

        when {
            cameraState.isRecording -> {
                visible = true
                label = Formatters.formatDuration(cameraState.recordingDurationMs)
                if (cameraState.isPaused) {
                    dotColor = VelumViewColors.AMBER
                    pillBg = VelumViewColors.AMBER_SOFT
                    textColor = VelumViewColors.AMBER
                    pulseDot = false
                } else {
                    dotColor = VelumViewColors.CRIMSON
                    pillBg = VelumViewColors.CRIMSON_SOFT
                    textColor = VelumViewColors.DARK_TEXT
                    pulseDot = true
                }
            }
            cameraState.isStartingRecording -> {
                visible = true
                label = "准备"
                dotColor = VelumViewColors.CRIMSON
                pillBg = VelumViewColors.CRIMSON_SOFT
                pulseDot = true
            }
            audioState.isRecording -> {
                visible = true
                label = Formatters.formatDuration(audioState.durationMs)
                if (audioState.isPaused) {
                    dotColor = VelumViewColors.AMBER
                    pillBg = VelumViewColors.AMBER_SOFT
                    textColor = VelumViewColors.AMBER
                    pulseDot = false
                } else {
                    dotColor = VelumViewColors.CRIMSON
                    pillBg = VelumViewColors.CRIMSON_SOFT
                    textColor = VelumViewColors.DARK_TEXT
                    pulseDot = true
                }
            }
            audioState.isStarting -> {
                visible = true
                label = "准备"
                dotColor = VelumViewColors.CRIMSON
                pillBg = VelumViewColors.CRIMSON_SOFT
                pulseDot = true
            }
            isBursting -> {
                visible = true
                label = "$burstCount/${CameraSessionManager.MAX_BURST_SHOTS}"
                dotColor = VelumViewColors.AMBER
                pillBg = VelumViewColors.AMBER_SOFT
                textColor = VelumViewColors.AMBER
                pulseDot = true
            }
            transientStatus != null -> {
                visible = true
                label = transientStatus
                showDot = false
                pillBg = NEUTRAL_TILE_BG
                textColor = if (transientStatus.startsWith("✓")) VelumViewColors.EMERALD else VelumViewColors.DARK_TEXT
            }
            else -> {
                visible = false
            }
        }

        if (!visible) {
            stopStatusPulse()
            statusPill.visibility = View.GONE
            return false
        }

        statusPill.visibility = View.VISIBLE
        statusPill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(11f).toFloat()
            setColor(pillBg)
        }
        statusDot.visibility = if (showDot) View.VISIBLE else View.GONE
        statusDot.background = dotDrawable(dotColor)
        val compact = label.length >= 6
        statusPill.setPadding(dp(if (compact) 2.5f else 4f), 0, dp(if (compact) 2.5f else 4f), 0)
        (statusDot.layoutParams as? LinearLayout.LayoutParams)?.let { dotLp ->
            val targetDotSize = dp(if (compact) 4f else 5f)
            val targetMarginEnd = dp(if (compact) 2f else 3f)
            if (dotLp.width != targetDotSize || dotLp.marginEnd != targetMarginEnd) {
                dotLp.width = targetDotSize
                dotLp.height = targetDotSize
                dotLp.marginEnd = targetMarginEnd
                statusDot.layoutParams = dotLp
            }
        }
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, if (compact) 8f else 9.5f)
        statusText.text = label
        statusText.setTextColor(textColor)

        if (showDot && pulseDot && rootView.visibility == View.VISIBLE) {
            ensureStatusPulse()
        } else {
            stopStatusPulse()
        }
        return true
    }

    private fun ensureStatusPulse() {
        if (statusDotPulse?.isRunning == true) return
        statusDotPulse?.cancel()
        statusDotPulse = ObjectAnimator.ofFloat(statusDot, View.ALPHA, 1f, 0.28f).apply {
            duration = 720L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopStatusPulse() {
        statusDotPulse?.cancel()
        statusDotPulse = null
        statusDot.alpha = 1f
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildTileContainer(
        heightDp: Float,
        contentDesc: String,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = contentDesc
            setPadding(dp(4f), dp(5f), dp(4f), dp(5f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(heightDp)
            )
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(70L).start()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    }
                }
                false
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buildTileIcon(iconRes: Int, sizeDp: Float): ImageView {
        return ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(VelumViewColors.DARK_TEXT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }
    }

    private fun buildTileLabel(initialText: String): TextView {
        return TextView(context).apply {
            text = initialText
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(VelumViewColors.DARK_TEXT)
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(3f)
            }
        }
    }

    private fun tileBackground(fillColor: Int, strokeColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14f).toFloat()
            setColor(fillColor)
            setStroke(dp(1f).coerceAtLeast(1), strokeColor)
        }
    }

    private fun dotDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    /**
     * Intercepts horizontal outward swipes anywhere on the rail (including header, dividers,
     * and tiles) to smoothly dismiss the rail back to the screen edge without breaking tile taps.
     */
    private inner class SwipeDismissRailLayout(context: Context) : LinearLayout(context) {
        private var downRawX = 0f
        private var downRawY = 0f
        private var trackingOutwardSwipe = false
        private var dismissedInGesture = false
        private var lastOutwardPx = 0f

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    trackingOutwardSwipe = false
                    dismissedInGesture = false
                    lastOutwardPx = 0f
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    val outwardPx = if (dockSideIsLeft()) -dx else dx
                    if (outwardPx > touchSlopPx && abs(dx) > abs(dy) * 1.15f) {
                        trackingOutwardSwipe = true
                        lastOutwardPx = outwardPx
                        val visualShift = outwardPx.coerceIn(0f, dp(18f).toFloat()) * if (dockSideIsLeft()) -1f else 1f
                        translationX = visualShift
                        if (outwardPx >= dp(SWIPE_DISMISS_DP)) {
                            dismissedInGesture = true
                            onSwipeDismiss()
                        }
                        return true
                    }
                    return false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    trackingOutwardSwipe = false
                    return false
                }
            }
            return super.onInterceptTouchEvent(ev)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    trackingOutwardSwipe = false
                    dismissedInGesture = false
                    lastOutwardPx = 0f
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dismissedInGesture) return true
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    val outwardPx = if (dockSideIsLeft()) -dx else dx
                    if (!trackingOutwardSwipe && outwardPx > touchSlopPx && abs(dx) > abs(dy) * 1.15f) {
                        trackingOutwardSwipe = true
                    }
                    if (trackingOutwardSwipe) {
                        lastOutwardPx = outwardPx
                        val visualShift = outwardPx.coerceIn(0f, dp(18f).toFloat()) * if (dockSideIsLeft()) -1f else 1f
                        translationX = visualShift
                        if (outwardPx >= dp(SWIPE_DISMISS_DP)) {
                            dismissedInGesture = true
                            onSwipeDismiss()
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dismissedInGesture) {
                        val releaseOutwardPx = if (dockSideIsLeft()) -(event.rawX - downRawX) else (event.rawX - downRawX)
                        if (event.actionMasked == MotionEvent.ACTION_UP &&
                            trackingOutwardSwipe &&
                            maxOf(lastOutwardPx, releaseOutwardPx) >= dp(SWIPE_DISMISS_DP)
                        ) {
                            dismissedInGesture = true
                            onSwipeDismiss()
                        } else if (translationX != 0f) {
                            animate().translationX(0f).setDuration(120L).start()
                        }
                    }
                    trackingOutwardSwipe = false
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    companion object {
        private const val RAIL_CARD_W_DP = 64f
        private const val EDGE_MARGIN_DP = 8f
        private const val INNER_MARGIN_DP = 4f
        private const val VERTICAL_MARGIN_DP = 4f

        private const val STATUS_PILL_H_DP = 22f
        private const val STATUS_PILL_BOTTOM_GAP_DP = 5f
        private const val MODE_TILE_H_DP = 58f
        private const val LENS_TILE_H_DP = 50f
        private const val WINDOW_TILE_H_DP = 48f
        private const val TILE_GAP_DP = 5f
        private const val DIVIDER_MARGIN_DP = 6f
        private const val SWIPE_DISMISS_DP = 16f

        const val WINDOW_WIDTH_DP = RAIL_CARD_W_DP + EDGE_MARGIN_DP + INNER_MARGIN_DP // 76dp
        const val WINDOW_HEIGHT_IDLE_DP = 196f
        const val WINDOW_HEIGHT_LIVE_DP = 224f

        private const val NEUTRAL_TILE_BG = 0x16FFFFFF
        private const val NEUTRAL_TILE_STROKE = 0x14FFFFFF
        private const val AMBER_TILE_STROKE = 0x4DF59E0B
        private const val CRIMSON_TILE_STROKE = 0x52EF4444
        private const val EMERALD_TILE_STROKE = 0x4D10B981
        private const val DIVIDER_COLOR = 0x22FFFFFF
        private const val DOT_INACTIVE_COLOR = 0x47FFFFFF
    }
}
