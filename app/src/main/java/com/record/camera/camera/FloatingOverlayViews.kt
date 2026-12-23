package com.record.camera.camera

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import com.record.camera.R
import com.record.camera.ui.theme.VelumViewColors
import com.record.camera.util.Formatters
import java.util.Locale

/**
 * Builds, styles, animates, and renders the programmatic View hierarchy of [FloatingCameraService].
 * Holding every child reference inside one disposable object prevents scattered nullable view fields.
 */
internal class FloatingOverlayViews(
    private val context: Context,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onClose()
        fun onDock()
        fun onCycleZoom()
        fun onToggleOptions()
        fun onToggleStealth()
        fun onCycleAlpha()
        fun onToggleSize()
        fun onStartAutoCapture()
        fun onOpenMainApp()
        fun onBottomLeftTap()
        fun onSwitchLens()
        fun onSelectCaptureMode(mode: CaptureMode)
        fun onCycleCaptureMode()
        fun onOpenPanel()
    }

    private val density: Float get() = context.resources.displayMetrics.density
    private fun dp(value: Float): Int = (value * density + 0.5f).toInt()

    // Docked views
    val tabView: FrameLayout
    val dockMenuView: FloatingDockMenuView
    val dockMenu: View get() = dockMenuView.rootView
    private val stealthLine: View
    private var stealthBreathingAnimator: ObjectAnimator? = null
    private val standardCapsule: FrameLayout
    private val capsuleModeIcon: ImageView
    private val capsuleRecordDot: View

    // Expanded panel views
    val panelView: LinearLayout
    val topBar: LinearLayout
    val previewWrapper: FrameLayout
    val controlsBar: LinearLayout
    val previewView: PreviewView
    val previewSurface: Preview.SurfaceProvider
    val shutterOuter: FrameLayout

    private val statusText: TextView
    private val shutterFlashView: View
    private val focusRingView: View
    private val zoomChip: TextView
    private val optionsToggleChip: TextView
    private val optionsOverlay: LinearLayout
    private val stealthModeChip: TextView
    private val alphaChip: TextView
    private val sizeChip: TextView
    private val autoCaptureChip: TextView
    private val actionLeftChip: TextView
    private val shutterInner: View

    val rootView: FrameLayout

    var isOptionsMenuOpen: Boolean = false
        private set
    private var onOutsideTouch: (() -> Unit)? = null
    private var lastStealthLineStateKey: String = ""

    init {
        // --- 1. Docked tab ---------------------------------------------------
        val tab = FrameLayout(context).apply {
            background = null
            contentDescription = "悬浮相机贴边条"
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (v.width > 0 && v.height > 0) {
                    v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
                }
            }
        }

        stealthLine = View(context).apply {
            background = stealthLineDrawable(recording = false)
            alpha = STEALTH_LINE_IDLE_ALPHA
            layoutParams = FrameLayout.LayoutParams(dp(STEALTH_LINE_W_DP), dp(STEALTH_LINE_H_DP)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
            }
        }
        tab.addView(stealthLine)

        standardCapsule = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(dp(CAPSULE_W_DP), dp(CAPSULE_H_DP)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
            }
            elevation = dp(8f).toFloat()
        }
        capsuleModeIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_float_mode_photo)
            imageTintList = ColorStateList.valueOf(COLOR_TEXT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER)
        }
        capsuleRecordDot = View(context).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_CRIMSON)
            }
            layoutParams = FrameLayout.LayoutParams(dp(8f), dp(8f), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(8f)
                marginEnd = dp(7f)
            }
        }
        standardCapsule.addView(capsuleModeIcon)
        standardCapsule.addView(capsuleRecordDot)
        tab.addView(standardCapsule)
        tabView = tab

        dockMenuView = FloatingDockMenuView(
            context = context,
            onCycleMode = { callbacks.onCycleCaptureMode() },
            onSwitchLens = { callbacks.onSwitchLens() },
            onOpenPanel = { callbacks.onOpenPanel() }
        )

        // --- 2. Expanded panel -----------------------------------------------
        panelView = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(14f).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(2f), dp(4f), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(42f)
            )
        }
        topBar.addView(topIconButton(R.drawable.ic_float_close, "关闭悬浮窗") { callbacks.onClose() })

        statusText = TextView(context).apply {
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            fontFeatureSettings = "tnum"
            setTextColor(COLOR_TEXT)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        topBar.addView(statusText)
        topBar.addView(topIconButton(R.drawable.ic_float_dock, "贴边收起") { callbacks.onDock() })

        previewWrapper = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { setMargins(dp(8f), dp(2f), dp(8f), dp(2f)) }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(16f).toFloat())
                }
            }
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(16f).toFloat()
            }
        }

        previewView = PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        previewWrapper.addView(previewView)
        previewSurface = previewView.surfaceProvider

        shutterFlashView = View(context).apply {
            setBackgroundColor(COLOR_WHITE)
            alpha = 0f
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        previewWrapper.addView(shutterFlashView)

        focusRingView = View(context).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(1.8f).coerceAtLeast(2), COLOR_AMBER)
            }
            layoutParams = FrameLayout.LayoutParams(dp(44f), dp(44f))
        }
        previewWrapper.addView(focusRingView)

        zoomChip = TextView(context).apply {
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_WHITE)
            text = "1.0x"
            gravity = Gravity.CENTER
            setPadding(dp(11f), dp(6f), dp(11f), dp(6f))
            background = overlayCornerPillDrawable()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply { setMargins(dp(8f), 0, 0, dp(8f)) }
            setOnClickListener { callbacks.onCycleZoom() }
        }
        previewWrapper.addView(zoomChip)

        optionsToggleChip = TextView(context).apply {
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_TEXT)
            text = "选项"
            gravity = Gravity.CENTER
            setPadding(dp(11f), dp(6f), dp(11f), dp(6f))
            background = overlayCornerPillDrawable()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply { setMargins(0, 0, dp(8f), dp(8f)) }
            setOnClickListener { callbacks.onToggleOptions() }
        }
        previewWrapper.addView(optionsToggleChip)

        optionsOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            isClickable = true
            setPadding(dp(10f), dp(10f), dp(10f), dp(6f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14f).toFloat()
                setColor(0xEB101016.toInt())
                setStroke(dp(1f).coerceAtLeast(1), COLOR_CARD_STROKE)
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply { setMargins(dp(8f), dp(8f), dp(8f), dp(42f)) }
        }

        stealthModeChip = buildOverlayMenuItem("隐蔽模式") { callbacks.onToggleStealth() }
        alphaChip = buildOverlayMenuItem("透明度：半透") { callbacks.onCycleAlpha() }
        sizeChip = buildOverlayMenuItem("窗口尺寸：紧凑") { callbacks.onToggleSize() }
        autoCaptureChip = buildOverlayMenuItem("自动盲拍") { callbacks.onStartAutoCapture() }
        val openAppOption = buildOverlayMenuItem("打开主界面") { callbacks.onOpenMainApp() }

        optionsOverlay.addView(stealthModeChip)
        optionsOverlay.addView(alphaChip)
        optionsOverlay.addView(sizeChip)
        optionsOverlay.addView(autoCaptureChip)
        optionsOverlay.addView(openAppOption)
        previewWrapper.addView(optionsOverlay)

        // Bottom controls
        controlsBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(4f), dp(12f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(74f)
            )
        }

        actionLeftChip = TextView(context).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            text = "照片"
            isClickable = true
            setPadding(dp(13f), dp(10f), dp(13f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { callbacks.onBottomLeftTap() }
        }

        shutterOuter = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(60f), dp(60f)).apply {
                marginStart = dp(6f)
                marginEnd = dp(6f)
            }
            background = ringDrawable(COLOR_WHITE)
        }
        shutterInner = View(context).apply {
            layoutParams = FrameLayout.LayoutParams(dp(44f), dp(44f), Gravity.CENTER)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_WHITE)
            }
        }
        shutterOuter.addView(shutterInner)

        val flip = ImageView(context).apply {
            setImageResource(R.drawable.ic_float_flip)
            setColorFilter(COLOR_TEXT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(11f), dp(11f), dp(11f), dp(11f))
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
            contentDescription = "切换摄像头"
            setOnClickListener { callbacks.onSwitchLens() }
        }

        controlsBar.addView(actionLeftChip)
        controlsBar.addView(Space(context), LinearLayout.LayoutParams(0, 1, 1f))
        controlsBar.addView(shutterOuter)
        controlsBar.addView(Space(context), LinearLayout.LayoutParams(0, 1, 1f))
        controlsBar.addView(flip)

        panelView.addView(topBar)
        panelView.addView(previewWrapper)
        panelView.addView(controlsBar)

        rootView = object : FrameLayout(context) {
            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    onOutsideTouch?.invoke()
                    return true
                }
                return super.onTouchEvent(event)
            }
        }.apply {
            clipChildren = false
            clipToPadding = false
            addView(tabView)
            addView(dockMenu)
            addView(panelView)
        }
    }

    fun setOutsideTouchListener(listener: (() -> Unit)?) {
        onOutsideTouch = listener
    }

    fun setDockMenuOpen(open: Boolean, dockSide: Int = FloatingCameraPrefs.SIDE_RIGHT) {
        dockMenuView.applyDockSide(dockSide == FloatingCameraPrefs.SIDE_LEFT)
        dockMenu.visibility = if (open) View.VISIBLE else View.GONE
        tabView.visibility = if (open) View.GONE else View.VISIBLE
        if (open) {
            stopStealthBreathing()
        }
    }

    fun setDockMenuSwipeHandler(onSwipeToDock: () -> Unit) {
        dockMenuView.setSwipeDismissHandler(onSwipeToDock)
    }

    fun setDockMenuSideProvider(provider: () -> Boolean) {
        dockMenuView.setSideProvider(provider)
    }

    fun cancelAllAnimations() {
        stopStealthBreathing()
        dockMenuView.cancelAnimations()
        stealthLine.animate().cancel()
        standardCapsule.animate().cancel()
        panelView.animate().cancel()
        tabView.animate().cancel()
    }

    fun setOptionsMenuOpen(open: Boolean) {
        isOptionsMenuOpen = open
        optionsOverlay.visibility = if (open) View.VISIBLE else View.GONE
        optionsToggleChip.apply {
            text = if (open) "收起" else "选项"
            setTextColor(if (open) COLOR_AMBER else COLOR_TEXT)
        }
    }

    fun applyDockedVisuals(
        dockSide: Int,
        isStealthMode: Boolean,
        isRecordingActive: Boolean,
        isRecordingPaused: Boolean = false,
        isBursting: Boolean = false
    ) {
        val isLeft = dockSide == FloatingCameraPrefs.SIDE_LEFT
        val edgeGravity = Gravity.CENTER_VERTICAL or if (isLeft) Gravity.START else Gravity.END

        stealthLine.visibility = if (isStealthMode) View.VISIBLE else View.GONE
        (stealthLine.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.gravity = edgeGravity
            stealthLine.layoutParams = lp
        }
        updateStealthLineAppearance(
            isStealthMode = isStealthMode,
            isRecordingActive = isRecordingActive,
            isRecordingPaused = isRecordingPaused,
            isBursting = isBursting,
            force = true
        )

        standardCapsule.visibility = if (isStealthMode) View.GONE else View.VISIBLE
        (standardCapsule.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.gravity = edgeGravity
            standardCapsule.layoutParams = lp
        }
        standardCapsule.background = capsuleDrawable(isLeft)
    }

    fun applyPanelVisualStyle(
        isStealthMode: Boolean,
        isLargePanel: Boolean,
        stealthAlpha: Float,
        stealthAlphaLabel: String,
        autoIntervalSec: Int,
        autoShotsPerRound: Int
    ) {
        panelView.alpha = if (isStealthMode) stealthAlpha else 1f
        panelView.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20f).toFloat()
            setColor(if (isStealthMode) COLOR_STEALTH_CARD_BG else COLOR_CARD_BG)
            setStroke(
                dp(1f).coerceAtLeast(1),
                if (isStealthMode) COLOR_STEALTH_STROKE else COLOR_CARD_STROKE
            )
        }

        stealthModeChip.text = if (isStealthMode) "模式：隐蔽（点此切标准）" else "模式：标准（点此切隐蔽）"
        stealthModeChip.setTextColor(if (isStealthMode) COLOR_TEXT else COLOR_AMBER)

        alphaChip.visibility = if (isStealthMode) View.VISIBLE else View.GONE
        alphaChip.text = "透明度：$stealthAlphaLabel"

        sizeChip.text = if (isLargePanel) "窗口尺寸：大窗" else "窗口尺寸：标准"

        autoCaptureChip.text = "启动盲拍 (${autoIntervalSec}s × ${autoShotsPerRound}张)"
        autoCaptureChip.setTextColor(COLOR_AMBER)
    }

    fun showDockedPressFeedback(isStealthMode: Boolean, mode: CaptureMode) {
        if (isStealthMode) {
            stopStealthBreathing()
            stealthLine.animate().cancel()
            stealthLine.background = stealthLineColorDrawable(modeAccentColor(mode))
            stealthLine.animate().alpha(0.90f).setDuration(60).start()
        } else {
            standardCapsule.animate().scaleX(0.94f).scaleY(0.94f).setDuration(60).start()
        }
    }

    fun restoreDockedTouchVisual(
        isStealthMode: Boolean,
        isRecordingActive: Boolean,
        isRecordingPaused: Boolean,
        isBursting: Boolean
    ) {
        if (isStealthMode) {
            updateStealthLineAppearance(
                isStealthMode = true,
                isRecordingActive = isRecordingActive,
                isRecordingPaused = isRecordingPaused,
                isBursting = isBursting,
                force = true
            )
        }
        standardCapsule.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
    }

    fun pulseStealthLine(
        color: Int,
        peakAlpha: Float,
        settleMs: Long,
        isStealthMode: Boolean,
        isDockedVisible: Boolean,
        isRecordingActiveProvider: () -> Boolean,
        isRecordingPausedProvider: () -> Boolean
    ) {
        if (!isStealthMode || !isDockedVisible) return
        stopStealthBreathing()
        stealthLine.animate().cancel()
        stealthLine.background = stealthLineColorDrawable(color)
        stealthLine.alpha = peakAlpha
        val recording = isRecordingActiveProvider()
        val paused = isRecordingPausedProvider()
        val targetAlpha = when {
            recording && paused -> STEALTH_LINE_PAUSED_ALPHA
            recording -> STEALTH_LINE_RECORD_ALPHA
            else -> STEALTH_LINE_IDLE_ALPHA
        }
        stealthLine.animate()
            .alpha(targetAlpha)
            .setDuration(settleMs)
            .withEndAction {
                updateStealthLineAppearance(
                    isStealthMode = isStealthMode,
                    isRecordingActive = isRecordingActiveProvider(),
                    isRecordingPaused = isRecordingPausedProvider(),
                    isBursting = false,
                    force = true
                )
            }
            .start()
    }

    private fun updateStealthLineAppearance(
        isStealthMode: Boolean,
        isRecordingActive: Boolean,
        isRecordingPaused: Boolean,
        isBursting: Boolean,
        force: Boolean = false
    ) {
        val visible = isStealthMode && tabView.visibility == View.VISIBLE
        val stateKey = "$visible/$isRecordingActive/$isRecordingPaused/$isBursting"
        if (!force && stateKey == lastStealthLineStateKey) return
        lastStealthLineStateKey = stateKey

        if (!visible) {
            stopStealthBreathing()
            return
        }

        stealthLine.animate().cancel()
        when {
            isRecordingActive && !isRecordingPaused -> {
                stealthLine.background = stealthLineColorDrawable(COLOR_CRIMSON)
                ensureStealthBreathing()
            }
            isRecordingActive && isRecordingPaused -> {
                stopStealthBreathing()
                stealthLine.background = stealthLineColorDrawable(COLOR_AMBER)
                stealthLine.alpha = STEALTH_LINE_PAUSED_ALPHA
            }
            isBursting -> {
                stopStealthBreathing()
                stealthLine.background = stealthLineColorDrawable(COLOR_AMBER)
                stealthLine.alpha = 0.90f
            }
            else -> {
                stopStealthBreathing()
                stealthLine.background = stealthLineColorDrawable(COLOR_WHITE)
                stealthLine.alpha = STEALTH_LINE_IDLE_ALPHA
            }
        }
    }

    private fun ensureStealthBreathing() {
        if (stealthBreathingAnimator?.isRunning == true) return
        stealthBreathingAnimator?.cancel()
        stealthBreathingAnimator = ObjectAnimator.ofFloat(
            stealthLine,
            View.ALPHA,
            STEALTH_LINE_RECORD_ALPHA,
            0.38f
        ).apply {
            duration = 920L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopStealthBreathing() {
        stealthBreathingAnimator?.cancel()
        stealthBreathingAnimator = null
    }

    private fun modeAccentColor(mode: CaptureMode): Int = when (mode) {
        CaptureMode.PHOTO -> COLOR_AMBER
        CaptureMode.VIDEO -> COLOR_CRIMSON
        CaptureMode.AUDIO -> COLOR_EMERALD
    }

    fun flashShutterOverlay() {
        shutterFlashView.animate().cancel()
        shutterFlashView.visibility = View.VISIBLE
        shutterFlashView.alpha = 0.6f
        shutterFlashView.animate()
            .alpha(0f)
            .setDuration(140)
            .withEndAction { shutterFlashView.visibility = View.GONE }
            .start()
    }

    fun showFocusRing(x: Float, y: Float, isStealthMode: Boolean) {
        if (previewView.width <= 0 || previewView.height <= 0) return
        val half = dp(22f)
        focusRingView.animate().cancel()
        focusRingView.translationX = (x - half).coerceIn(0f, (previewView.width - half * 2).toFloat().coerceAtLeast(0f))
        focusRingView.translationY = (y - half).coerceIn(0f, (previewView.height - half * 2).toFloat().coerceAtLeast(0f))
        focusRingView.visibility = View.VISIBLE
        focusRingView.alpha = if (isStealthMode) 0.55f else 0.92f
        focusRingView.scaleX = 1.25f
        focusRingView.scaleY = 1.25f
        focusRingView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(140)
            .withEndAction {
                focusRingView.animate()
                    .alpha(0f)
                    .setStartDelay(550)
                    .setDuration(220)
                    .withEndAction { focusRingView.visibility = View.GONE }
                    .start()
            }
            .start()
    }

    fun render(
        state: CameraSessionState,
        audioState: AudioRecordingState,
        isStealthMode: Boolean,
        isBursting: Boolean,
        burstCount: Int,
        transientStatus: String?
    ): Boolean {
        val videoRecording = state.isRecording || state.isStartingRecording
        val audioRecording = audioState.isRecording || audioState.isStarting
        val anyRecording = videoRecording || audioRecording
        val anyPaused = (state.isRecording && state.isPaused) || (audioState.isRecording && audioState.isPaused)

        statusText.text = when {
            transientStatus != null -> transientStatus
            isBursting -> if (isStealthMode) {
                "$burstCount/${CameraSessionManager.MAX_BURST_SHOTS}"
            } else {
                "连拍 $burstCount/${CameraSessionManager.MAX_BURST_SHOTS}"
            }
            state.isStartingRecording -> if (isStealthMode) "…" else "启动录像…"
            state.isRecording -> {
                val dur = Formatters.formatDuration(state.recordingDurationMs)
                if (state.isPaused) "‖ $dur" else "● $dur"
            }
            audioState.isStarting -> if (isStealthMode) "…" else "启动录音…"
            audioState.isRecording -> {
                val dur = Formatters.formatDuration(audioState.durationMs)
                if (audioState.isPaused) "‖ $dur" else "● $dur"
            }
            isStealthMode -> when (state.captureMode) {
                CaptureMode.PHOTO -> "照片"
                CaptureMode.VIDEO -> "录像"
                CaptureMode.AUDIO -> "录音"
            }
            state.captureMode == CaptureMode.VIDEO -> "录像模式"
            state.captureMode == CaptureMode.AUDIO -> "录音模式"
            else -> "照片 · 长按连拍"
        }
        statusText.setTextColor(
            when {
                anyRecording && !anyPaused && !isStealthMode -> COLOR_CRIMSON
                anyRecording && anyPaused -> COLOR_AMBER
                isStealthMode -> COLOR_TEXT_DIM
                else -> COLOR_TEXT
            }
        )

        updateStealthLineAppearance(
            isStealthMode = isStealthMode,
            isRecordingActive = anyRecording,
            isRecordingPaused = anyPaused,
            isBursting = isBursting
        )

        capsuleModeIcon.setImageResource(
            when (state.captureMode) {
                CaptureMode.PHOTO -> R.drawable.ic_float_mode_photo
                CaptureMode.VIDEO -> R.drawable.ic_float_mode_video
                CaptureMode.AUDIO -> R.drawable.ic_float_mode_audio
            }
        )
        capsuleModeIcon.imageTintList = ColorStateList.valueOf(
            when {
                anyRecording && !anyPaused -> COLOR_CRIMSON
                anyRecording && anyPaused -> COLOR_AMBER
                state.captureMode == CaptureMode.AUDIO -> COLOR_EMERALD
                else -> COLOR_TEXT
            }
        )
        capsuleRecordDot.visibility = if (anyRecording) View.VISIBLE else View.GONE
        if (anyRecording) {
            capsuleRecordDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (anyPaused) COLOR_AMBER else COLOR_CRIMSON)
            }
        }

        zoomChip.text = String.format(Locale.US, "%.1fx", state.currentZoomRatio)

        if (state.isRecording) {
            actionLeftChip.text = if (state.isPaused) "继续" else "暂停"
            actionLeftChip.background = pillDrawable(if (state.isPaused) COLOR_AMBER else COLOR_PAUSE_BG)
            actionLeftChip.setTextColor(if (state.isPaused) COLOR_OBSIDIAN else COLOR_WHITE)
        } else if (state.captureMode == CaptureMode.AUDIO && audioState.isRecording) {
            actionLeftChip.text = if (audioState.isPaused) "继续" else "暂停"
            actionLeftChip.background = pillDrawable(if (audioState.isPaused) COLOR_AMBER else COLOR_PAUSE_BG)
            actionLeftChip.setTextColor(if (audioState.isPaused) COLOR_OBSIDIAN else COLOR_WHITE)
        } else {
            val video = state.captureMode == CaptureMode.VIDEO
            val audio = state.captureMode == CaptureMode.AUDIO
            actionLeftChip.text = when (state.captureMode) {
                CaptureMode.PHOTO -> "照片"
                CaptureMode.VIDEO -> "录像"
                CaptureMode.AUDIO -> "录音"
            }
            actionLeftChip.background = pillDrawable(
                when {
                    isStealthMode -> COLOR_STEALTH_CHIP_BG
                    video -> COLOR_CRIMSON
                    audio -> COLOR_EMERALD
                    else -> COLOR_AMBER
                }
            )
            actionLeftChip.setTextColor(
                when {
                    isStealthMode -> when {
                        video -> COLOR_CRIMSON
                        audio -> COLOR_EMERALD
                        else -> COLOR_TEXT
                    }
                    video -> COLOR_WHITE
                    else -> COLOR_OBSIDIAN
                }
            )
        }

        val shutterRecording = videoRecording || (state.captureMode == CaptureMode.AUDIO && audioRecording)
        renderShutter(state, isStealthMode, isBursting, shutterRecording)

        return dockMenuView.render(
            cameraState = state,
            audioState = audioState,
            isBursting = isBursting,
            burstCount = burstCount,
            transientStatus = transientStatus
        )
    }

    private fun renderShutter(
        state: CameraSessionState,
        isStealthMode: Boolean,
        isBursting: Boolean,
        recording: Boolean
    ) {
        val video = state.captureMode == CaptureMode.VIDEO
        val size = if (recording) dp(26f) else dp(44f)
        val color = when {
            recording -> COLOR_CRIMSON
            isBursting -> COLOR_AMBER
            video -> COLOR_CRIMSON
            else -> COLOR_WHITE
        }

        val params = shutterInner.layoutParams
        if (params is FrameLayout.LayoutParams && params.width != size) {
            shutterInner.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
        }

        shutterInner.background = GradientDrawable().apply {
            shape = if (recording) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
            cornerRadius = if (recording) dp(7f).toFloat() else size / 2f
            setColor(color)
        }

        shutterOuter.background = ringDrawable(
            when {
                isBursting -> COLOR_AMBER
                isStealthMode -> COLOR_TEXT_DIM
                else -> COLOR_WHITE
            }
        )
    }

    private fun buildOverlayMenuItem(label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_TEXT)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10f).toFloat()
                setColor(0x18FFFFFF)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(5f) }
            setOnClickListener { onClick() }
        }
    }

    private fun topIconButton(iconRes: Int, description: String, onClick: () -> Unit): ImageView {
        return ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(COLOR_TEXT_DIM)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = description
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(dp(40f), dp(42f))
            setOnClickListener { onClick() }
        }
    }

    private fun pillDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(15f).toFloat()
        setColor(color)
    }

    private fun overlayCornerPillDrawable(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(12f).toFloat()
        setColor(COLOR_OVERLAY_PILL)
    }

    private fun stealthLineDrawable(recording: Boolean): GradientDrawable =
        stealthLineColorDrawable(if (recording) COLOR_CRIMSON else COLOR_WHITE)

    private fun stealthLineColorDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(STEALTH_LINE_W_DP / 2f).toFloat()
        setColor(color)
    }

    private fun capsuleDrawable(isLeft: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        val r = dp(18f).toFloat()
        cornerRadii = if (isLeft) {
            floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
        } else {
            floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        }
        setColor(COLOR_CARD_BG)
        setStroke(dp(1f).coerceAtLeast(1), COLOR_CARD_STROKE)
    }

    private fun ringDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.TRANSPARENT)
        setStroke(dp(3f).coerceAtLeast(1), color)
    }

    companion object {
        private const val STEALTH_LINE_W_DP = 4.5f
        private const val STEALTH_LINE_H_DP = 68f
        private const val STEALTH_LINE_IDLE_ALPHA = 0.45f
        private const val STEALTH_LINE_RECORD_ALPHA = 0.86f
        private const val STEALTH_LINE_PAUSED_ALPHA = 0.72f
        private const val CAPSULE_W_DP = 38f
        private const val CAPSULE_H_DP = 58f

        const val COLOR_CARD_BG = VelumViewColors.DARK_CARD_BG
        const val COLOR_STEALTH_CARD_BG = 0xD909090D.toInt()
        const val COLOR_CARD_STROKE = VelumViewColors.DARK_STROKE
        const val COLOR_STEALTH_STROKE = 0x1AFFFFFF
        const val COLOR_OVERLAY_PILL = 0x8A09090B.toInt()
        const val COLOR_STEALTH_CHIP_BG = 0x33FFFFFF
        const val COLOR_PAUSE_BG = 0x3DFFFFFF
        const val COLOR_TEXT = VelumViewColors.DARK_TEXT
        const val COLOR_TEXT_DIM = VelumViewColors.DARK_TEXT_DIM
        const val COLOR_AMBER = VelumViewColors.AMBER
        const val COLOR_CRIMSON = VelumViewColors.CRIMSON
        const val COLOR_EMERALD = VelumViewColors.EMERALD
        const val COLOR_OBSIDIAN = VelumViewColors.OBSIDIAN
        const val COLOR_WHITE = VelumViewColors.WHITE
    }
}
