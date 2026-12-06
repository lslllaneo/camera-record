package com.record.camera.camera

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.record.camera.MainActivity
import com.record.camera.R
import com.record.camera.VelumApplication
import com.record.camera.ui.theme.VelumViewColors
import com.record.camera.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

/**
 * Always-on-top floating camera window supporting two seamless modes in one engine:
 *
 * 1. Stealth Mode (default on entry):
 *    - Opens docked as a subtle edge bar (with system gesture exclusion so it never
 *      fights Android edge-back navigation) and gives a brief arrival pulse + haptic.
 *    - Docked gestures (Option A):
 *        * Single tap  -> silent blind capture (1 photo or start/stop video) + haptic
 *        * Double tap  -> expand translucent viewfinder panel
 *        * Long press  -> blind burst (photo) / pause or start recording (video)
 *        * Vertical drag -> reposition along edge
 *    - Expanded panel supports adjustable translucency (极淡 / 半透 / 清晰), flick-off-edge
 *      to hide immediately, and optional idle auto-dock (never interrupts recording).
 *
 * 2. Standard PiP Mode (1-tap toggle inside panel or notification):
 *    - Solid viewfinder card, never auto-hides, parks cleanly on left/right edges when dragged.
 *    - Docked state is a clear camera capsule (single tap expands immediately).
 */
class FloatingCameraService : LifecycleService() {

    private val app: VelumApplication get() = application as VelumApplication
    private val sessionManager: CameraSessionManager get() = app.cameraSessionManager
    private val repository get() = app.repository

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var prefs: FloatingCameraPrefs
    private lateinit var haptics: FloatingHaptics
    private var touchSlopPx: Int = 18

    private var layoutParams: WindowManager.LayoutParams? = null
    private var rootView: FrameLayout? = null

    // Docked views
    private var tabView: FrameLayout? = null
    private var stealthLine: View? = null
    private var standardCapsule: FrameLayout? = null
    private var capsuleRecordDot: View? = null

    // Expanded panel views
    private var panelView: LinearLayout? = null
    private var statusText: TextView? = null
    private var previewView: PreviewView? = null
    private var previewSurface: Preview.SurfaceProvider? = null
    private var shutterFlashView: View? = null
    private var focusRingView: View? = null
    private var zoomChip: TextView? = null
    private var optionsToggleChip: TextView? = null
    private var optionsOverlay: LinearLayout? = null
    private var stealthModeChip: TextView? = null
    private var alphaChip: TextView? = null
    private var sizeChip: TextView? = null
    private var autoCaptureChip: TextView? = null
    private var actionLeftChip: TextView? = null
    private var shutterOuter: FrameLayout? = null
    private var shutterInner: View? = null

    // Mode & UI state
    private var isStealthMode = true
    private var isLargePanel = false
    private var expanded = false
    private var isOptionsMenuOpen = false
    private var dockSide = FloatingCameraPrefs.SIDE_RIGHT

    // Capture & lifecycle state
    private var isCapturingSingle = false
    private var isBursting = false
    private var burstCount = 0
    private var burstJob: Job? = null
    private var burstHoldArmed = false
    private var burstStartedByHold = false
    private var transientStatus: String? = null
    private var isCameraBinding = false
    private val pendingCameraActions = mutableListOf<(Boolean) -> Unit>()

    private var snapAnimator: ValueAnimator? = null
    private var pendingSingleTapRunnable: Runnable? = null
    private var tabLongPressRunnable: Runnable? = null

    private var pendingTeardown = false
    private var teardownCompleted = false
    private var startedForeground = false
    private var lastNotificationKey: String = ""
    private var lastRenderedRecording = false

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(NotificationManager::class.java)
        prefs = FloatingCameraPrefs(this)
        haptics = FloatingHaptics(this)
        touchSlopPx = ViewConfiguration.get(this).scaledTouchSlop.coerceAtLeast(dp(6f))
        ensureChannel()

        scope.launch {
            sessionManager.state.collect { state ->
                if (rootView != null) render(state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_SHOW -> showOverlay()
            ACTION_DOCK -> dock()
            ACTION_TOGGLE_EXPAND -> if (expanded) dock() else expand()
            ACTION_TOGGLE_STEALTH -> toggleStealthMode(fromNotification = true)
            ACTION_TOGGLE_PAUSE -> {
                sessionManager.togglePauseRecording()
                haptics.recordingPaused()
            }
            ACTION_STOP -> teardown()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val lp = layoutParams ?: return
        handler.post {
            if (expanded) {
                clampPanel(lp)
            } else {
                applyDockedParams(lp, centerY = null)
            }
            applyLayoutParams()
            updateGestureExclusion()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        snapAnimator?.cancel()
        burstJob?.cancel()
        scope.cancel()
        forceTeardown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------- setup

    private fun showOverlay() {
        if (pendingTeardown) {
            pendingTeardown = false
            handler.removeCallbacks(forceTeardownRunnable)
        }
        if (rootView != null) {
            expand()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("需要“显示在其他应用上层”权限")
            stopSelf()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            toast("请先授予相机权限")
            stopSelf()
            return
        }
        if (sessionManager.isBoundToRecordingService) {
            Log.w(TAG, "overlay blocked: recording service owns camera")
            toast("后台录像进行中，无法开启悬浮相机")
            stopSelf()
            return
        }
        if (sessionManager.isBoundToAutoCaptureService) {
            Log.w(TAG, "overlay blocked: auto capture owns camera")
            toast("自动盲拍运行中，请先停止")
            stopSelf()
            return
        }

        // Default to Stealth Mode on every new session; restore user's preferred edge & size.
        isStealthMode = true
        dockSide = prefs.dockSide
        isLargePanel = prefs.isLargePanel

        startForegroundNow()
        buildOverlayViews()
        if (rootView == null) return

        ensureCameraBound { ready ->
            if (!ready) {
                toast("悬浮相机启动失败")
                teardown()
                return@ensureCameraBound
            }
            render(sessionManager.state.value)
            if (!expanded) {
                scheduleIdleCameraRelease()
            }
        }
    }

    private fun buildOverlayViews() {
        val tab = buildTab()
        val panel = buildPanel()
        val root = FrameLayout(this).apply {
            addView(tab)
            addView(panel)
        }

        val params = WindowManager.LayoutParams(
            dockedWidthPx,
            dockedHeightPx,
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

        layoutParams = params
        rootView = root
        tabView = tab
        panelView = panel

        // Stealth Mode enters docked & ready; Standard Mode enters expanded.
        expanded = !isStealthMode
        if (expanded) {
            tab.visibility = View.GONE
            panel.visibility = View.VISIBLE
            applyExpandedParams(params)
        } else {
            panel.visibility = View.GONE
            tab.visibility = View.VISIBLE
            applyDockedVisuals()
            val safe = safeRect()
            val centerY = safe.top + ((safe.height()) * prefs.dockYFraction).toInt()
            applyDockedParams(params, centerY = centerY)
        }

        runCatching { windowManager.addView(root, params) }
            .onFailure {
                Log.w(TAG, "Failed to add floating window", it)
                toast("无法显示悬浮窗")
                teardown()
                return
            }

        if (expanded) {
            previewSurface?.let { sessionManager.attachPreviewSurface(it) }
        }
        applyPanelVisualStyle()
        render(sessionManager.state.value)
        updateGestureExclusion()

        if (!expanded && isStealthMode) {
            // Brief arrival pulse + gentle haptic so user immediately sees where the stealth bar sits.
            haptics.arrival()
            val settleMs = if (!prefs.hasShownStealthHint) 1600L else 1100L
            pulseStealthLine(COLOR_WHITE, peakAlpha = 0.95f, settleMs = settleMs)
            if (!prefs.hasShownStealthHint) {
                prefs.hasShownStealthHint = true
                toast("右侧边缘条已就绪：向内滑展开 · 单击盲拍 · 长按连拍")
            }
        }
    }

    // -------------------------------------------------------------- docked UI

    private fun buildTab(): FrameLayout {
        val tab = FrameLayout(this).apply {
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

        // 1) Stealth Mode: ultra-slim vertical edge bar
        val line = View(this).apply {
            background = stealthLineDrawable(recording = false)
            alpha = STEALTH_LINE_IDLE_ALPHA
            layoutParams = FrameLayout.LayoutParams(dp(STEALTH_LINE_W_DP), dp(STEALTH_LINE_H_DP)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
            }
        }
        tab.addView(line)
        stealthLine = line

        // 2) Standard Mode: crisp half-pill camera capsule
        val capsule = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(CAPSULE_W_DP), dp(CAPSULE_H_DP)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
            }
            elevation = dp(8f).toFloat()
        }
        val camIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_float_camera)
            setColorFilter(COLOR_TEXT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER)
        }
        val recDot = View(this).apply {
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
        capsule.addView(camIcon)
        capsule.addView(recDot)
        tab.addView(capsule)
        standardCapsule = capsule
        capsuleRecordDot = recDot

        attachTabGestures(tab)
        return tab
    }

    private fun updateGestureExclusion() {
        val tab = tabView ?: return
        if (!expanded && tab.width > 0 && tab.height > 0) {
            tab.systemGestureExclusionRects = listOf(Rect(0, 0, tab.width, tab.height))
        } else {
            tab.systemGestureExclusionRects = emptyList()
        }
    }

    private fun applyDockedVisuals() {
        val isLeft = dockSide == FloatingCameraPrefs.SIDE_LEFT
        val edgeGravity = Gravity.CENTER_VERTICAL or if (isLeft) Gravity.START else Gravity.END

        stealthLine?.let { line ->
            line.visibility = if (isStealthMode) View.VISIBLE else View.GONE
            (line.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.gravity = edgeGravity
                line.layoutParams = lp
            }
            val recording = isRecordingActive(sessionManager.state.value)
            line.background = stealthLineDrawable(recording)
            line.alpha = if (recording) STEALTH_LINE_RECORD_ALPHA else STEALTH_LINE_IDLE_ALPHA
        }

        standardCapsule?.let { capsule ->
            capsule.visibility = if (isStealthMode) View.GONE else View.VISIBLE
            (capsule.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.gravity = edgeGravity
                capsule.layoutParams = lp
            }
            capsule.background = capsuleDrawable(isLeft)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTabGestures(tab: View) {
        var downRawX = 0f
        var downRawY = 0f
        var startY = 0
        var dragging = false
        var expandedBySwipe = false
        var longPressTriggered = false
        var secondTapDetected = false
        val swipeExpandPx = dp(24f)

        tab.setOnTouchListener { _, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelIdleCameraRelease()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startY = lp.y
                    dragging = false
                    expandedBySwipe = false
                    longPressTriggered = false

                    // Cancel pending single-tap blind shot immediately on the 2nd tap's DOWN
                    // so double-tap NEVER fires a photo even if UP lands slightly past the window.
                    if (isStealthMode && pendingSingleTapRunnable != null) {
                        cancelPendingSingleTap()
                        secondTapDetected = true
                    } else {
                        secondTapDetected = false
                    }

                    if (isStealthMode) {
                        stealthLine?.animate()?.alpha(0.82f)?.setDuration(60)?.start()
                    } else {
                        standardCapsule?.animate()?.scaleX(0.94f)?.scaleY(0.94f)?.setDuration(60)?.start()
                    }

                    cancelTabLongPress()
                    if (!secondTapDetected) {
                        val longPressDelay = if (isStealthMode) STEALTH_LONG_PRESS_MS else STANDARD_LONG_PRESS_MS
                        val runnable = Runnable {
                            longPressTriggered = true
                            cancelPendingSingleTap()
                            onDockedLongPress()
                        }
                        tabLongPressRunnable = runnable
                        handler.postDelayed(runnable, longPressDelay)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (longPressTriggered || expandedBySwipe) return@setOnTouchListener true
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY

                    // Inward horizontal swipe from edge immediately expands the floating camera!
                    val isLeft = dockSide == FloatingCameraPrefs.SIDE_LEFT
                    val pulledInward = if (isLeft) dx > swipeExpandPx else dx < -swipeExpandPx
                    if (!dragging && pulledInward && abs(dx) > abs(dy) * 1.25f) {
                        cancelTabLongPress()
                        cancelPendingSingleTap()
                        secondTapDetected = false
                        expandedBySwipe = true
                        restoreDockedTouchVisual()
                        haptics.uiTap()
                        expand()
                        return@setOnTouchListener true
                    }

                    if (!dragging && (abs(dy) > touchSlopPx || abs(dx) > touchSlopPx)) {
                        cancelTabLongPress()
                        cancelPendingSingleTap()
                        secondTapDetected = false
                        if (abs(dy) >= abs(dx) * 0.7f) {
                            dragging = true
                        }
                    }

                    if (dragging) {
                        lp.y = startY + dy.toInt()
                        clampDockedY(lp)
                        applyLayoutParams()
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    cancelTabLongPress()
                    restoreDockedTouchVisual()

                    when {
                        expandedBySwipe -> {
                            expandedBySwipe = false
                        }
                        dragging -> {
                            saveDockYFraction(lp)
                            scheduleIdleCameraRelease()
                        }
                        longPressTriggered -> {
                            if (isBursting) stopBurst(silent = isStealthMode)
                            scheduleIdleCameraRelease()
                        }
                        isStealthMode && secondTapDetected -> {
                            secondTapDetected = false
                            haptics.uiTap()
                            expand()
                        }
                        isStealthMode -> {
                            // Wait briefly for a potential 2nd tap; otherwise blind capture.
                            val singleTap = Runnable {
                                pendingSingleTapRunnable = null
                                performBlindSingleAction()
                            }
                            pendingSingleTapRunnable = singleTap
                            handler.postDelayed(singleTap, DOUBLE_TAP_MS)
                        }
                        else -> {
                            // Standard mode: single tap expands immediately.
                            haptics.uiTap()
                            expand()
                        }
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    cancelTabLongPress()
                    secondTapDetected = false
                    restoreDockedTouchVisual()
                    if (longPressTriggered && isBursting) {
                        stopBurst(silent = isStealthMode)
                    }
                    scheduleIdleCameraRelease()
                    true
                }

                else -> false
            }
        }
    }

    private fun restoreDockedTouchVisual() {
        val recording = isRecordingActive(sessionManager.state.value)
        stealthLine?.animate()
            ?.alpha(if (recording) STEALTH_LINE_RECORD_ALPHA else STEALTH_LINE_IDLE_ALPHA)
            ?.setDuration(140)
            ?.start()
        standardCapsule?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(100)?.start()
    }

    private fun onDockedLongPress() {
        val state = sessionManager.state.value
        if (state.captureMode == CaptureMode.VIDEO) {
            if (state.isRecording) {
                sessionManager.togglePauseRecording()
                haptics.recordingPaused()
                if (isStealthMode) pulseStealthLine(COLOR_AMBER, 0.85f, 360L)
            } else if (!state.isStartingRecording) {
                startVideoCapture(silent = isStealthMode)
            }
            return
        }

        if (isStealthMode) {
            // Stealth long press -> blind burst capture until release.
            pulseStealthLine(COLOR_AMBER, 0.85f, 360L)
            ensureCameraBound { ready ->
                if (ready) startBurst(silent = true) else haptics.error()
            }
        } else {
            // Standard mode long press -> quick single shot without expanding.
            performBlindSingleAction()
        }
    }

    private fun performBlindSingleAction() {
        val state = sessionManager.state.value
        if (state.isStartingRecording) return

        if (state.captureMode == CaptureMode.VIDEO) {
            if (state.isRecording) {
                sessionManager.stopRecording()
            } else {
                startVideoCapture(silent = isStealthMode)
            }
            return
        }

        if (isCapturingSingle) return
        if (isStealthMode) {
            pulseStealthLine(COLOR_AMBER, 0.85f, 320L)
        }
        captureSinglePhoto(silent = isStealthMode)
    }

    private fun pulseStealthLine(color: Int, peakAlpha: Float, settleMs: Long) {
        val line = stealthLine ?: return
        if (!isStealthMode || expanded) return
        line.animate().cancel()
        line.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(STEALTH_LINE_W_DP / 2f).toFloat()
            setColor(color)
        }
        line.alpha = peakAlpha
        val targetAlpha = if (isRecordingActive(sessionManager.state.value)) {
            STEALTH_LINE_RECORD_ALPHA
        } else {
            STEALTH_LINE_IDLE_ALPHA
        }
        line.animate()
            .alpha(targetAlpha)
            .setDuration(settleMs)
            .withEndAction {
                val recording = isRecordingActive(sessionManager.state.value)
                line.background = stealthLineDrawable(recording)
            }
            .start()
    }

    // ------------------------------------------------------------- expanded UI

    private fun buildPanel(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(14f).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // --- Clean 3-slot top bar: Close | Status | Dock (generous touch targets) ---
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(2f), dp(4f), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(42f)
            )
        }

        val closeBtn = topIconButton(R.drawable.ic_float_close, "关闭悬浮窗") {
            haptics.uiTap()
            teardown()
        }
        topBar.addView(closeBtn)

        val status = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_TEXT)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        topBar.addView(status)
        statusText = status

        val dockBtn = topIconButton(R.drawable.ic_float_dock, "贴边收起") {
            haptics.uiTap()
            dock()
        }
        topBar.addView(dockBtn)

        attachPanelDrag(topBar, allowTapToFocus = false)

        // --- Uncluttered preview container ----------------------------------
        val previewWrapper = FrameLayout(this).apply {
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

        val preview = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        previewWrapper.addView(preview)
        previewView = preview
        previewSurface = preview.surfaceProvider

        // Shutter white flash overlay (Standard Mode visual feedback)
        val flashOverlay = View(this).apply {
            setBackgroundColor(COLOR_WHITE)
            alpha = 0f
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        previewWrapper.addView(flashOverlay)
        shutterFlashView = flashOverlay

        // Tap-to-focus ring indicator
        val focusRing = View(this).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(1.8f).coerceAtLeast(2), COLOR_AMBER)
            }
            layoutParams = FrameLayout.LayoutParams(dp(44f), dp(44f))
        }
        previewWrapper.addView(focusRing)
        focusRingView = focusRing

        // Only 2 clean bottom-corner pills inside preview (right in the thumb zone above shutter)
        val zoom = TextView(this).apply {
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
            ).apply {
                setMargins(dp(8f), 0, 0, dp(8f))
            }
            setOnClickListener {
                haptics.uiTap()
                sessionManager.cycleQuickZoom()
                resetAutoHide()
            }
        }
        previewWrapper.addView(zoom)
        zoomChip = zoom

        val optionsBtn = TextView(this).apply {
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
            ).apply {
                setMargins(0, 0, dp(8f), dp(8f))
            }
            setOnClickListener {
                haptics.uiTap()
                setOptionsMenuOpen(!isOptionsMenuOpen)
                resetAutoHide()
            }
        }
        previewWrapper.addView(optionsBtn)
        optionsToggleChip = optionsBtn

        // Expandable translucent quick-options overlay inside preview (opens right above bottom pills)
        val menuOverlay = LinearLayout(this).apply {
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
            ).apply {
                setMargins(dp(8f), dp(8f), dp(8f), dp(42f))
            }
        }

        val stealthOption = buildOverlayMenuItem("隐蔽模式") {
            haptics.uiTap()
            toggleStealthMode(fromNotification = false)
            resetAutoHide()
        }
        stealthModeChip = stealthOption
        menuOverlay.addView(stealthOption)

        val opacityOption = buildOverlayMenuItem("透明度：半透") {
            haptics.uiTap()
            prefs.cycleStealthAlpha()
            applyPanelVisualStyle()
            resetAutoHide()
        }
        alphaChip = opacityOption
        menuOverlay.addView(opacityOption)

        val sizeOption = buildOverlayMenuItem("窗口尺寸：紧凑") {
            haptics.uiTap()
            togglePanelSize()
            applyPanelVisualStyle()
        }
        sizeChip = sizeOption
        menuOverlay.addView(sizeOption)

        val autoOption = buildOverlayMenuItem("自动盲拍") {
            setOptionsMenuOpen(false)
            startAutoCaptureFromOverlay()
        }
        autoCaptureChip = autoOption
        menuOverlay.addView(autoOption)

        val openAppOption = buildOverlayMenuItem("打开主界面") {
            haptics.uiTap()
            setOptionsMenuOpen(false)
            openMainApp()
        }
        menuOverlay.addView(openAppOption)

        previewWrapper.addView(menuOverlay)
        optionsOverlay = menuOverlay

        attachPanelDrag(previewWrapper, allowTapToFocus = true)

        // --- Ergonomic bottom controls (larger touch targets + draggable) ---
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(4f), dp(12f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(74f)
            )
        }
        attachPanelDrag(controls, allowTapToFocus = false)

        val leftChip = TextView(this).apply {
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
            setOnClickListener {
                haptics.uiTap()
                setOptionsMenuOpen(false)
                onBottomLeftChipTap()
                resetAutoHide()
            }
        }
        actionLeftChip = leftChip

        val outer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(60f), dp(60f)).apply {
                marginStart = dp(6f)
                marginEnd = dp(6f)
            }
            background = ringDrawable(COLOR_WHITE)
        }
        val inner = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(44f), dp(44f), Gravity.CENTER)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_WHITE)
            }
        }
        outer.addView(inner)
        shutterOuter = outer
        shutterInner = inner
        attachShutterGestures(outer)

        val flip = ImageView(this).apply {
            setImageResource(R.drawable.ic_float_flip)
            setColorFilter(COLOR_TEXT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(11f), dp(11f), dp(11f), dp(11f))
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
            contentDescription = "切换摄像头"
            setOnClickListener {
                haptics.uiTap()
                setOptionsMenuOpen(false)
                switchLens()
                resetAutoHide()
            }
        }

        controls.addView(leftChip)
        controls.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(outer)
        controls.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(flip)

        card.addView(topBar)
        card.addView(previewWrapper)
        card.addView(controls)
        return card
    }

    private fun buildOverlayMenuItem(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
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
            ).apply {
                bottomMargin = dp(5f)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun setOptionsMenuOpen(open: Boolean) {
        isOptionsMenuOpen = open
        optionsOverlay?.visibility = if (open) View.VISIBLE else View.GONE
        optionsToggleChip?.apply {
            text = if (open) "收起" else "选项"
            setTextColor(if (open) COLOR_AMBER else COLOR_TEXT)
        }
    }

    private fun topIconButton(iconRes: Int, description: String, onClick: () -> Unit): ImageView {
        return ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(COLOR_TEXT_DIM)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = description
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(dp(40f), dp(42f))
            setOnClickListener { onClick() }
        }
    }

    private fun applyPanelVisualStyle() {
        val card = panelView ?: return
        val targetAlpha = if (isStealthMode) prefs.currentStealthAlpha() else 1f
        card.alpha = targetAlpha
        card.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20f).toFloat()
            setColor(if (isStealthMode) COLOR_STEALTH_CARD_BG else COLOR_CARD_BG)
            setStroke(
                dp(1f).coerceAtLeast(1),
                if (isStealthMode) COLOR_STEALTH_STROKE else COLOR_CARD_STROKE
            )
        }

        stealthModeChip?.let { chip ->
            chip.text = if (isStealthMode) "模式：隐蔽（点此切标准）" else "模式：标准（点此切隐蔽）"
            chip.setTextColor(if (isStealthMode) COLOR_TEXT else COLOR_AMBER)
        }

        alphaChip?.let { chip ->
            chip.visibility = if (isStealthMode) View.VISIBLE else View.GONE
            chip.text = "透明度：${prefs.currentStealthAlphaLabel()}"
        }

        sizeChip?.let { chip ->
            chip.text = if (isLargePanel) "窗口尺寸：大窗" else "窗口尺寸：标准"
        }

        val autoCfg = app.appSettings.state.value
        autoCaptureChip?.apply {
            text = "启动盲拍 (${autoCfg.autoIntervalSec}s × ${autoCfg.autoShotsPerRound}张)"
            setTextColor(COLOR_AMBER)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachPanelDrag(handle: View, allowTapToFocus: Boolean) {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        handle.setOnTouchListener { _, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    resetAutoHide()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startRawX
                    val dy = event.rawY - startRawY
                    if (!moved && (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx)) {
                        moved = true
                    }
                    if (moved) {
                        val physical = physicalRect()
                        val safe = safeRect()
                        val maxOverhang = panelWidthPx / 2
                        lp.x = (startX + dx.toInt()).coerceIn(
                            physical.left - maxOverhang,
                            physical.right - panelWidthPx + maxOverhang
                        )
                        lp.y = (startY + dy.toInt()).coerceIn(
                            safe.top,
                            (safe.bottom - panelHeightPx).coerceAtLeast(safe.top)
                        )
                        applyLayoutParams()

                        // Visual cue when dragged far enough off-edge to dock on release.
                        val hidden = offscreenAmount(lp)
                        val baseAlpha = if (isStealthMode) prefs.currentStealthAlpha() else 1f
                        panelView?.alpha = if (hidden > panelWidthPx * FLICK_DOCK_RATIO) {
                            (baseAlpha * 0.58f).coerceAtLeast(0.22f)
                        } else {
                            baseAlpha
                        }
                        resetAutoHide()
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        onPanelDragReleased(lp)
                    } else if (allowTapToFocus) {
                        if (isOptionsMenuOpen) {
                            setOptionsMenuOpen(false)
                        } else {
                            focusAt(event.x, event.y)
                        }
                    }
                    resetAutoHide()
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (moved) {
                        onPanelDragReleased(lp)
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun offscreenAmount(lp: WindowManager.LayoutParams): Int {
        val safe = safeRect()
        val hiddenLeft = (safe.left - lp.x).coerceAtLeast(0)
        val hiddenRight = (lp.x + panelWidthPx - safe.right).coerceAtLeast(0)
        return maxOf(hiddenLeft, hiddenRight)
    }

    private fun onPanelDragReleased(lp: WindowManager.LayoutParams) {
        val safe = safeRect()
        val hiddenLeft = (safe.left - lp.x).coerceAtLeast(0)
        val hiddenRight = (lp.x + panelWidthPx - safe.right).coerceAtLeast(0)
        val dockThreshold = (panelWidthPx * FLICK_DOCK_RATIO).toInt()

        when {
            hiddenLeft > dockThreshold -> {
                dockSide = FloatingCameraPrefs.SIDE_LEFT
                prefs.dockSide = dockSide
                haptics.uiTap()
                dock()
            }
            hiddenRight > dockThreshold -> {
                dockSide = FloatingCameraPrefs.SIDE_RIGHT
                prefs.dockSide = dockSide
                haptics.uiTap()
                dock()
            }
            else -> {
                // Keep free user placement inside safe area; only gently clamp if partially off-edge.
                applyPanelVisualStyle()
                val centerX = lp.x + panelWidthPx / 2
                val nearLeft = centerX < (safe.left + safe.right) / 2
                dockSide = if (nearLeft) FloatingCameraPrefs.SIDE_LEFT else FloatingCameraPrefs.SIDE_RIGHT
                prefs.dockSide = dockSide
                val clampedX = lp.x.coerceIn(safe.left, (safe.right - panelWidthPx).coerceAtLeast(safe.left))
                if (clampedX != lp.x) {
                    animateWindowX(lp, clampedX)
                }
                saveExpandedYFraction(lp)
            }
        }
    }

    private fun animateWindowX(lp: WindowManager.LayoutParams, targetX: Int) {
        snapAnimator?.cancel()
        val startX = lp.x
        if (startX == targetX) return
        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 160L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                if (!expanded || rootView == null) {
                    anim.cancel()
                    return@addUpdateListener
                }
                lp.x = anim.animatedValue as Int
                applyLayoutParams()
            }
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachShutterGestures(shutter: View) {
        shutter.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    burstHoldArmed = true
                    burstStartedByHold = false
                    shutter.animate().scaleX(0.92f).scaleY(0.92f).setDuration(75).start()
                    haptics.uiTap()
                    handler.postDelayed(burstHoldRunnable, BURST_HOLD_MS)
                    resetAutoHide()
                    true
                }

                MotionEvent.ACTION_UP -> {
                    shutter.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    burstHoldArmed = false
                    handler.removeCallbacks(burstHoldRunnable)
                    if (burstStartedByHold) {
                        stopBurst(silent = isStealthMode)
                    } else {
                        onShutterTap()
                    }
                    burstStartedByHold = false
                    resetAutoHide()
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    shutter.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    burstHoldArmed = false
                    handler.removeCallbacks(burstHoldRunnable)
                    if (burstStartedByHold) {
                        stopBurst(silent = isStealthMode)
                    }
                    burstStartedByHold = false
                    true
                }

                else -> true
            }
        }
    }

    // ------------------------------------------------------------- interaction

    private fun focusAt(x: Float, y: Float) {
        val pv = previewView ?: return
        if (pv.width <= 0 || pv.height <= 0) return
        val point = pv.meteringPointFactory.createPoint(x, y)
        sessionManager.triggerFocusAndMetering(point)
        haptics.uiTap()

        val ring = focusRingView ?: return
        val half = dp(22f)
        ring.animate().cancel()
        ring.translationX = (x - half).coerceIn(0f, (pv.width - half * 2).toFloat().coerceAtLeast(0f))
        ring.translationY = (y - half).coerceIn(0f, (pv.height - half * 2).toFloat().coerceAtLeast(0f))
        ring.visibility = View.VISIBLE
        ring.alpha = if (isStealthMode) 0.55f else 0.92f
        ring.scaleX = 1.25f
        ring.scaleY = 1.25f
        ring.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(140)
            .withEndAction {
                ring.animate()
                    .alpha(0f)
                    .setStartDelay(550)
                    .setDuration(220)
                    .withEndAction { ring.visibility = View.GONE }
                    .start()
            }
            .start()
    }

    private fun onShutterTap() {
        val state = sessionManager.state.value
        if (state.isStartingRecording) return

        if (state.captureMode == CaptureMode.VIDEO) {
            if (state.isRecording) {
                sessionManager.stopRecording()
            } else {
                startVideoCapture(silent = isStealthMode)
            }
            return
        }

        if (isCapturingSingle) return
        captureSinglePhoto(silent = isStealthMode)
    }

    private fun captureSinglePhoto(silent: Boolean) {
        isCapturingSingle = true
        ensureCameraBound { ready ->
            if (!ready) {
                isCapturingSingle = false
                haptics.error()
                if (!silent) toast("相机未就绪，请重试")
                return@ensureCameraBound
            }
            if (!silent && expanded) {
                flashShutterOverlay()
            }
            sessionManager.captureSinglePhoto { ok ->
                isCapturingSingle = false
                if (ok) {
                    haptics.photoSaved()
                    showTransientStatus(if (isStealthMode) "✓" else "已保存")
                } else {
                    haptics.error()
                    if (!silent) toast("拍照失败，请重试")
                }
                if (!expanded) scheduleIdleCameraRelease()
            }
        }
    }

    private fun startVideoCapture(silent: Boolean) {
        cancelIdleCameraRelease()
        ensureCameraBound { ready ->
            if (!ready) {
                haptics.error()
                if (!silent) toast("无法启动录像")
                return@ensureCameraBound
            }
            var notifiedStart = false
            sessionManager.startOverlayRecording(
                hasAudioPermission = hasAudioPermission(),
                onTickNotification = { _, _ ->
                    if (!notifiedStart && sessionManager.state.value.isRecording) {
                        notifiedStart = true
                        haptics.recordingStarted()
                        if (isStealthMode && !expanded) {
                            pulseStealthLine(COLOR_CRIMSON, 0.9f, 500L)
                        }
                    }
                    render(sessionManager.state.value)
                },
                onRecordingFinished = { onOverlayRecordingFinished() }
            )
        }
    }

    private fun onOverlayRecordingFinished() {
        haptics.recordingStopped()
        if (pendingTeardown) {
            forceTeardown()
            return
        }
        showTransientStatus(if (isStealthMode) "✓" else "录像已保存")
        render(sessionManager.state.value)
        updateNotification()
        resetAutoHide()
        if (!expanded) scheduleIdleCameraRelease()
    }

    private fun onBottomLeftChipTap() {
        val state = sessionManager.state.value
        if (state.isRecording) {
            sessionManager.togglePauseRecording()
            haptics.recordingPaused()
            return
        }
        if (state.isStartingRecording || isBursting) {
            if (!isStealthMode) toast("拍摄中无法切换模式")
            return
        }
        sessionManager.setCaptureMode(
            if (state.captureMode == CaptureMode.PHOTO) CaptureMode.VIDEO else CaptureMode.PHOTO
        )
        render(sessionManager.state.value)
    }

    private fun switchLens() {
        val state = sessionManager.state.value
        if (state.isRecording || state.isStartingRecording || isBursting) {
            if (!isStealthMode) toast("录制中无法切换摄像头")
            return
        }
        sessionManager.toggleLensFacing()
        isCameraBinding = true
        sessionManager.bindForOverlay(this, hasVisiblePreview = expanded) { ready ->
            isCameraBinding = false
            if (ready && expanded) {
                previewSurface?.let { sessionManager.attachPreviewSurface(it) }
            } else if (!ready) {
                haptics.error()
                if (!isStealthMode) toast("切换摄像头失败")
            }
            render(sessionManager.state.value)
        }
    }

    private fun toggleStealthMode(fromNotification: Boolean) {
        isStealthMode = !isStealthMode
        applyPanelVisualStyle()
        applyDockedVisuals()

        if (!expanded) {
            val lp = layoutParams
            if (lp != null) {
                applyDockedParams(lp, centerY = null)
                applyLayoutParams()
                updateGestureExclusion()
            }
            if (isStealthMode) {
                pulseStealthLine(COLOR_WHITE, 0.85f, 700L)
            }
        } else {
            resetAutoHide()
        }

        if (!fromNotification) {
            showTransientStatus(if (isStealthMode) "隐蔽模式" else "标准小窗")
        }
        render(sessionManager.state.value)
        updateNotification()
    }

    private fun togglePanelSize() {
        if (!expanded) return
        val lp = layoutParams ?: return
        isLargePanel = !isLargePanel
        prefs.isLargePanel = isLargePanel
        applyExpandedParams(lp)
        applyLayoutParams()
        resetAutoHide()
    }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        runCatching { startActivity(intent) }
    }

    private fun startAutoCaptureFromOverlay() {
        val state = sessionManager.state.value
        if (state.isRecording || state.isStartingRecording || isBursting) {
            if (!isStealthMode) toast("请先结束当前拍摄")
            return
        }
        // Release overlay camera ownership first, start AutoCaptureService while overlay
        // window is still visible (Android 14/15 FGS exemption), then tear down overlay cleanly.
        sessionManager.unbindOverlay(triggerHandback = false)
        AutoCaptureService.start(this)
        forceTeardown(skipCameraUnbind = true)
    }

    private fun flashShutterOverlay() {
        val flash = shutterFlashView ?: return
        flash.animate().cancel()
        flash.visibility = View.VISIBLE
        flash.alpha = 0.6f
        flash.animate()
            .alpha(0f)
            .setDuration(140)
            .withEndAction { flash.visibility = View.GONE }
            .start()
    }

    private fun showTransientStatus(text: String) {
        transientStatus = text
        handler.removeCallbacks(clearTransientStatusRunnable)
        handler.postDelayed(clearTransientStatusRunnable, 1300L)
        render(sessionManager.state.value)
    }

    private val clearTransientStatusRunnable = Runnable {
        transientStatus = null
        render(sessionManager.state.value)
    }

    // -------------------------------------------------------------------- burst

    private val burstHoldRunnable = Runnable {
        if (!burstHoldArmed) return@Runnable
        val state = sessionManager.state.value
        if (state.captureMode == CaptureMode.PHOTO && !state.isRecording && !state.isStartingRecording) {
            burstHoldArmed = false
            burstStartedByHold = true
            ensureCameraBound { ready ->
                if (ready) startBurst(silent = isStealthMode) else haptics.error()
            }
        }
    }

    private fun startBurst(silent: Boolean) {
        if (isBursting) return
        val state = sessionManager.state.value
        if (state.captureMode != CaptureMode.PHOTO ||
            state.isRecording || state.isStartingRecording
        ) {
            return
        }

        cancelIdleCameraRelease()
        isBursting = true
        burstCount = 0
        sessionManager.setBurstFlashOverride(disableFlash = true)
        val groupId = "BURST_${System.currentTimeMillis()}"

        burstJob = scope.launch {
            var captured = 0
            try {
                while (isActive && isBursting && captured < MAX_BURST_SHOTS) {
                    val suffix = String.format(Locale.US, "%02d", captured + 1)
                    val file = repository.createPhotoFile(burstSuffix = suffix)
                    if (!sessionManager.captureBurstFrame(file)) break
                    captured++
                    burstCount = captured
                    haptics.burstTick()
                    repository.registerCapturedPhoto(file = file, burstGroupId = groupId)
                    render(sessionManager.state.value)
                }
            } finally {
                sessionManager.setBurstFlashOverride(disableFlash = false)
                isBursting = false
                if (captured > 0) {
                    haptics.photoSaved()
                    showTransientStatus(if (isStealthMode) "✓$captured" else "连拍 $captured 张")
                    if (!silent && captured > 1) {
                        toast("连拍完成，共 $captured 张已存入暗房")
                    }
                } else {
                    haptics.error()
                    if (!silent) toast("连拍失败，请重试")
                }
                burstCount = 0
                render(sessionManager.state.value)
                resetAutoHide()
                if (!expanded) scheduleIdleCameraRelease()
            }
        }
    }

    private fun stopBurst(silent: Boolean) {
        isBursting = false
        if (silent && !expanded) {
            restoreDockedTouchVisual()
        }
    }

    // --------------------------------------------------------- camera readiness

    private fun ensureCameraBound(onDone: (Boolean) -> Unit) {
        if (sessionManager.isBoundToOverlay && !isCameraBinding) {
            onDone(true)
            return
        }
        pendingCameraActions.add(onDone)
        if (isCameraBinding) return

        isCameraBinding = true
        sessionManager.bindForOverlay(this, hasVisiblePreview = expanded) { ready ->
            isCameraBinding = false
            val actions = pendingCameraActions.toList()
            pendingCameraActions.clear()
            if (ready && expanded) {
                previewSurface?.let { sessionManager.attachPreviewSurface(it) }
            }
            actions.forEach { it(ready) }
        }
    }

    private val idleCameraReleaseRunnable = Runnable {
        val state = sessionManager.state.value
        if (expanded || isBursting || state.isRecording || state.isStartingRecording) {
            return@Runnable
        }
        if (sessionManager.isBoundToOverlay) {
            Log.i(TAG, "Releasing idle overlay camera to save power")
            sessionManager.unbindOverlay(triggerHandback = false)
        }
    }

    private fun scheduleIdleCameraRelease() {
        handler.removeCallbacks(idleCameraReleaseRunnable)
        val state = sessionManager.state.value
        if (!expanded && !isBursting && !state.isRecording && !state.isStartingRecording) {
            handler.postDelayed(idleCameraReleaseRunnable, IDLE_CAMERA_RELEASE_MS)
        }
    }

    private fun cancelIdleCameraRelease() {
        handler.removeCallbacks(idleCameraReleaseRunnable)
    }

    // ------------------------------------------------------------------ layout

    private fun expand() {
        val lp = layoutParams ?: return
        if (expanded) {
            resetAutoHide()
            return
        }
        cancelPendingSingleTap()
        cancelTabLongPress()
        cancelIdleCameraRelease()

        expanded = true
        applyExpandedParams(lp)
        applyLayoutParams()

        val panel = panelView ?: return
        val tab = tabView
        handler.removeCallbacks(autoHideRunnable)

        tab?.visibility = View.GONE
        updateGestureExclusion()

        val targetAlpha = if (isStealthMode) prefs.currentStealthAlpha() else 1f
        panel.visibility = View.VISIBLE
        panel.animate().cancel()
        panel.alpha = 0f
        panel.scaleX = 0.92f
        panel.scaleY = 0.92f
        panel.animate().alpha(targetAlpha).scaleX(1f).scaleY(1f).setDuration(160).start()

        previewSurface?.let { sessionManager.attachPreviewSurface(it) }
        ensureCameraBound { ready ->
            if (!ready && !isStealthMode) toast("相机未就绪")
            render(sessionManager.state.value)
        }
        updateNotification()
        resetAutoHide()
    }

    private fun dock() {
        val lp = layoutParams ?: return
        if (!expanded) return

        snapAnimator?.cancel()
        expanded = false
        setOptionsMenuOpen(false)
        handler.removeCallbacks(autoHideRunnable)
        if (isBursting) stopBurst(silent = isStealthMode)

        val safe = safeRect()
        val centerY = (lp.y + panelHeightPx / 2).coerceIn(safe.top, safe.bottom)
        saveDockYFractionFromCenter(centerY)

        val panel = panelView
        val tab = tabView
        if (panel == null || tab == null) {
            previewSurface?.let { sessionManager.detachPreviewSurface(it) }
            applyDockedVisuals()
            applyDockedParams(lp, centerY)
            applyLayoutParams()
            updateGestureExclusion()
            scheduleIdleCameraRelease()
            updateNotification()
            return
        }

        panel.animate().cancel()
        panel.animate()
            .alpha(0f)
            .scaleX(0.9f)
            .scaleY(0.9f)
            .setDuration(120)
            .withEndAction {
                // Detach Preview surface before hiding PreviewView so CameraX doesn't
                // stall subsequent blind captures waiting on a GONE TextureView.
                previewSurface?.let { sessionManager.detachPreviewSurface(it) }
                applyDockedVisuals()
                applyDockedParams(lp, centerY)
                applyLayoutParams()
                panel.visibility = View.GONE
                applyPanelVisualStyle()
                panel.scaleX = 1f
                panel.scaleY = 1f

                tab.visibility = View.VISIBLE
                tab.alpha = 0f
                tab.animate().alpha(1f).setDuration(120).withEndAction {
                    updateGestureExclusion()
                }.start()
                scheduleIdleCameraRelease()
                updateNotification()
            }
            .start()
    }

    private fun applyExpandedParams(lp: WindowManager.LayoutParams) {
        val safe = safeRect()
        val centerY = if (lp.height > 0) lp.y + lp.height / 2 else safe.centerY()
        lp.width = panelWidthPx
        lp.height = panelHeightPx
        lp.x = if (dockSide == FloatingCameraPrefs.SIDE_LEFT) {
            safe.left
        } else {
            (safe.right - panelWidthPx).coerceAtLeast(safe.left)
        }
        lp.y = (centerY - panelHeightPx / 2)
            .coerceIn(safe.top, (safe.bottom - panelHeightPx).coerceAtLeast(safe.top))
    }

    private fun applyDockedParams(lp: WindowManager.LayoutParams, centerY: Int?) {
        val physical = physicalRect()
        val center = centerY ?: (lp.y + lp.height / 2)
        lp.width = dockedWidthPx
        lp.height = dockedHeightPx
        lp.x = if (dockSide == FloatingCameraPrefs.SIDE_LEFT) {
            physical.left
        } else {
            physical.right - dockedWidthPx
        }
        lp.y = center - dockedHeightPx / 2
        clampDockedY(lp)
    }

    private fun clampDockedY(lp: WindowManager.LayoutParams) {
        val safe = safeRect()
        lp.y = lp.y.coerceIn(safe.top, (safe.bottom - dockedHeightPx).coerceAtLeast(safe.top))
    }

    private fun clampPanel(lp: WindowManager.LayoutParams) {
        val safe = safeRect()
        lp.x = lp.x.coerceIn(safe.left, (safe.right - panelWidthPx).coerceAtLeast(safe.left))
        lp.y = lp.y.coerceIn(safe.top, (safe.bottom - panelHeightPx).coerceAtLeast(safe.top))
    }

    private fun saveDockYFraction(lp: WindowManager.LayoutParams) {
        saveDockYFractionFromCenter(lp.y + dockedHeightPx / 2)
    }

    private fun saveExpandedYFraction(lp: WindowManager.LayoutParams) {
        saveDockYFractionFromCenter(lp.y + panelHeightPx / 2)
    }

    private fun saveDockYFractionFromCenter(centerY: Int) {
        val safe = safeRect()
        val h = safe.height().coerceAtLeast(1)
        prefs.dockYFraction = ((centerY - safe.top).toFloat() / h).coerceIn(0.08f, 0.88f)
    }

    private fun applyLayoutParams() {
        val root = rootView ?: return
        val lp = layoutParams ?: return
        runCatching { windowManager.updateViewLayout(root, lp) }
    }

    private val autoHideRunnable = Runnable {
        if (!expanded || !isStealthMode) return@Runnable
        val state = sessionManager.state.value
        // Never yank the viewfinder away during active recording or burst.
        if (isBursting || state.isRecording || state.isStartingRecording) {
            return@Runnable
        }
        dock()
    }

    private fun resetAutoHide() {
        handler.removeCallbacks(autoHideRunnable)
        val state = sessionManager.state.value
        if (expanded && isStealthMode && !state.isRecording && !state.isStartingRecording && !isBursting) {
            handler.postDelayed(autoHideRunnable, STEALTH_AUTO_HIDE_MS)
        }
    }

    private fun cancelPendingSingleTap() {
        pendingSingleTapRunnable?.let { handler.removeCallbacks(it) }
        pendingSingleTapRunnable = null
    }

    private fun cancelTabLongPress() {
        tabLongPressRunnable?.let { handler.removeCallbacks(it) }
        tabLongPressRunnable = null
    }

    // ------------------------------------------------------------------ render

    private fun render(state: CameraSessionState) {
        val recording = isRecordingActive(state)

        statusText?.text = when {
            transientStatus != null -> transientStatus
            isBursting -> if (isStealthMode) "$burstCount/$MAX_BURST_SHOTS" else "连拍 $burstCount/$MAX_BURST_SHOTS"
            state.isStartingRecording -> if (isStealthMode) "…" else "启动录像…"
            state.isRecording -> {
                val dur = Formatters.formatDuration(state.recordingDurationMs)
                if (state.isPaused) "‖ $dur" else "● $dur"
            }
            isStealthMode -> if (state.captureMode == CaptureMode.PHOTO) "照片" else "录像"
            state.captureMode == CaptureMode.PHOTO -> "照片 · 长按连拍"
            else -> "录像模式"
        }
        statusText?.setTextColor(
            when {
                state.isRecording && !state.isPaused && !isStealthMode -> COLOR_CRIMSON
                isStealthMode -> COLOR_TEXT_DIM
                else -> COLOR_TEXT
            }
        )

        if (recording != lastRenderedRecording) {
            lastRenderedRecording = recording
            stealthLine?.let { line ->
                line.background = stealthLineDrawable(recording)
                line.alpha = if (recording) STEALTH_LINE_RECORD_ALPHA else STEALTH_LINE_IDLE_ALPHA
            }
        }
        capsuleRecordDot?.visibility = if (recording) View.VISIBLE else View.GONE

        zoomChip?.text = String.format(Locale.US, "%.1fx", state.currentZoomRatio)

        actionLeftChip?.let { chip ->
            if (state.isRecording) {
                chip.text = if (state.isPaused) "继续" else "暂停"
                chip.background = pillDrawable(if (state.isPaused) COLOR_AMBER else COLOR_PAUSE_BG)
                chip.setTextColor(if (state.isPaused) COLOR_OBSIDIAN else COLOR_WHITE)
            } else {
                val video = state.captureMode == CaptureMode.VIDEO
                chip.text = if (video) "录像" else "照片"
                chip.background = pillDrawable(
                    when {
                        isStealthMode -> COLOR_STEALTH_CHIP_BG
                        video -> COLOR_CRIMSON
                        else -> COLOR_AMBER
                    }
                )
                chip.setTextColor(
                    when {
                        isStealthMode -> if (video) COLOR_CRIMSON else COLOR_TEXT
                        video -> COLOR_WHITE
                        else -> COLOR_OBSIDIAN
                    }
                )
            }
        }

        renderShutter(state)

        val key = "${isStealthMode}/${expanded}/${state.isRecording}/${state.isPaused}/${state.recordingDurationMs / 1000}"
        if (key != lastNotificationKey) {
            lastNotificationKey = key
            updateNotification()
        }
    }

    private fun renderShutter(state: CameraSessionState) {
        val outer = shutterOuter ?: return
        val inner = shutterInner ?: return

        val video = state.captureMode == CaptureMode.VIDEO
        val recording = isRecordingActive(state)
        val size = if (recording) dp(26f) else dp(44f)
        val color = when {
            recording -> COLOR_CRIMSON
            isBursting -> COLOR_AMBER
            video -> COLOR_CRIMSON
            else -> COLOR_WHITE
        }

        val params = inner.layoutParams
        if (params is FrameLayout.LayoutParams && params.width != size) {
            inner.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
        }

        inner.background = GradientDrawable().apply {
            shape = if (recording) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
            cornerRadius = if (recording) dp(7f).toFloat() else size / 2f
            setColor(color)
        }

        outer.background = ringDrawable(
            when {
                isBursting -> COLOR_AMBER
                isStealthMode -> COLOR_TEXT_DIM
                else -> COLOR_WHITE
            }
        )
    }

    private fun isRecordingActive(state: CameraSessionState): Boolean =
        state.isRecording || state.isStartingRecording

    // ------------------------------------------------------------ notifications

    private fun startForegroundNow() {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (hasAudioPermission()) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            types
        )
        startedForeground = true
        isRunning = true
        QuickSettingsTiles.requestSync(this)
    }

    private fun updateNotification() {
        if (!startedForeground) return
        runCatching { notificationManager.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val state = sessionManager.state.value
        val timeText = Formatters.formatDuration(state.recordingDurationMs)

        val title = when {
            state.isRecording && state.isPaused -> "Velum · 已暂停 $timeText"
            state.isRecording -> if (isStealthMode) "Velum · 运行中 $timeText" else "悬浮相机 · 录像中 $timeText"
            state.isStartingRecording -> "Velum · 准备中…"
            isStealthMode -> "Velum · 隐蔽悬浮待命"
            else -> "悬浮相机已就绪"
        }

        val text = when {
            state.isRecording -> "单击边缘条结束录制，长按暂停/继续"
            isStealthMode -> "边缘细条：向内滑展开 · 单击盲拍 · 长按连拍"
            expanded -> "拖动预览区移位，甩出屏幕边缘贴边收起"
            else -> "点击屏幕边缘胶囊展开取景窗口"
        }

        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openIntent)

        if (state.isRecording) {
            val pauseLabel = if (state.isPaused) "继续" else "暂停"
            builder.addAction(0, pauseLabel, servicePendingIntent(11, ACTION_TOGGLE_PAUSE))
        } else {
            val expandLabel = if (expanded) "收起" else "展开"
            builder.addAction(0, expandLabel, servicePendingIntent(12, ACTION_TOGGLE_EXPAND))
        }

        val modeLabel = if (isStealthMode) "切标准" else "切隐蔽"
        builder.addAction(0, modeLabel, servicePendingIntent(14, ACTION_TOGGLE_STEALTH))
        builder.addAction(0, "关闭", servicePendingIntent(13, ACTION_STOP))
        return builder.build()
    }

    private fun servicePendingIntent(requestCode: Int, action: String): PendingIntent {
        return PendingIntent.getService(
            this,
            requestCode,
            Intent(this, FloatingCameraService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "悬浮相机",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持悬浮相机在其他应用上层运行"
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    // ----------------------------------------------------------------- teardown

    private val forceTeardownRunnable = Runnable { forceTeardown() }

    private fun teardown() {
        handler.removeCallbacks(burstHoldRunnable)
        handler.removeCallbacks(autoHideRunnable)
        handler.removeCallbacks(idleCameraReleaseRunnable)
        cancelPendingSingleTap()
        cancelTabLongPress()

        val state = sessionManager.state.value
        if (sessionManager.isBoundToOverlay && (state.isRecording || state.isStartingRecording)) {
            pendingTeardown = true
            sessionManager.stopRecording()
            handler.removeCallbacks(forceTeardownRunnable)
            handler.postDelayed(forceTeardownRunnable, 2500L)
            return
        }
        forceTeardown()
    }

    private fun forceTeardown(skipCameraUnbind: Boolean = false) {
        if (teardownCompleted) return
        teardownCompleted = true
        pendingTeardown = false
        snapAnimator?.cancel()
        burstJob?.cancel()
        burstJob = null
        isBursting = false
        isCapturingSingle = false
        isCameraBinding = false
        val cancelledActions = pendingCameraActions.toList()
        pendingCameraActions.clear()
        cancelledActions.forEach { it(false) }
        handler.removeCallbacksAndMessages(null)

        if (!skipCameraUnbind && sessionManager.isBoundToOverlay && sessionManager.state.value.isRecording) {
            sessionManager.stopRecording()
        }

        previewSurface?.let { runCatching { sessionManager.detachPreviewSurface(it) } }
        previewSurface = null
        previewView = null
        statusText = null
        stealthModeChip = null
        shutterFlashView = null
        focusRingView = null
        zoomChip = null
        optionsToggleChip = null
        optionsOverlay = null
        alphaChip = null
        sizeChip = null
        autoCaptureChip = null
        actionLeftChip = null
        shutterOuter = null
        shutterInner = null
        stealthLine = null
        standardCapsule = null
        capsuleRecordDot = null
        tabView = null
        panelView = null
        isOptionsMenuOpen = false

        rootView?.let { runCatching { windowManager.removeView(it) } }
        rootView = null
        layoutParams = null
        expanded = false

        if (!skipCameraUnbind) {
            sessionManager.unbindOverlayGracefully()
        }

        if (startedForeground) {
            startedForeground = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isRunning = false
        QuickSettingsTiles.requestSync(this)
        stopSelf()
    }

    // ------------------------------------------------------------------ helpers

    private val density: Float get() = resources.displayMetrics.density
    private fun dp(value: Float): Int = (value * density + 0.5f).toInt()

    private val panelWidthPx: Int get() = dp(if (isLargePanel) PANEL_LARGE_W_DP else PANEL_COMPACT_W_DP)
    private val panelHeightPx: Int get() = dp(if (isLargePanel) PANEL_LARGE_H_DP else PANEL_COMPACT_H_DP)
    private val dockedWidthPx: Int get() = dp(if (isStealthMode) STEALTH_TAB_W_DP else STANDARD_TAB_W_DP)
    private val dockedHeightPx: Int get() = dp(if (isStealthMode) STEALTH_TAB_H_DP else STANDARD_TAB_H_DP)

    private fun physicalRect(): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Rect(windowManager.currentWindowMetrics.bounds)
        }
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun safeRect(): Rect {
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

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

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

    private fun stealthLineDrawable(recording: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(STEALTH_LINE_W_DP / 2f).toFloat()
        setColor(if (recording) COLOR_CRIMSON else COLOR_WHITE)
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

    private fun toast(message: String) {
        runCatching { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        private const val TAG = "VelumOverlay"

        const val ACTION_SHOW = "com.record.camera.overlay.SHOW"
        const val ACTION_DOCK = "com.record.camera.overlay.DOCK"
        const val ACTION_TOGGLE_EXPAND = "com.record.camera.overlay.TOGGLE_EXPAND"
        const val ACTION_TOGGLE_STEALTH = "com.record.camera.overlay.TOGGLE_STEALTH"
        const val ACTION_TOGGLE_PAUSE = "com.record.camera.overlay.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.record.camera.overlay.STOP"

        private const val MAX_BURST_SHOTS = 30
        private const val BURST_HOLD_MS = 300L
        private const val DOUBLE_TAP_MS = 300L
        private const val STEALTH_LONG_PRESS_MS = 320L
        private const val STANDARD_LONG_PRESS_MS = 420L
        private const val STEALTH_AUTO_HIDE_MS = 15_000L
        private const val IDLE_CAMERA_RELEASE_MS = 180_000L
        private const val FLICK_DOCK_RATIO = 0.32f

        private const val PANEL_COMPACT_W_DP = 212f
        private const val PANEL_COMPACT_H_DP = 358f
        private const val PANEL_LARGE_W_DP = 258f
        private const val PANEL_LARGE_H_DP = 442f

        private const val STEALTH_TAB_W_DP = 32f
        private const val STEALTH_TAB_H_DP = 112f
        private const val STEALTH_LINE_W_DP = 4.5f
        private const val STEALTH_LINE_H_DP = 68f
        private const val STEALTH_LINE_IDLE_ALPHA = 0.45f
        private const val STEALTH_LINE_RECORD_ALPHA = 0.78f

        private const val STANDARD_TAB_W_DP = 42f
        private const val STANDARD_TAB_H_DP = 76f
        private const val CAPSULE_W_DP = 38f
        private const val CAPSULE_H_DP = 58f

        private const val CHANNEL_ID = "velum_floating_channel"
        private const val NOTIFICATION_ID = 1002

        private val COLOR_CARD_BG = VelumViewColors.DARK_CARD_BG
        private val COLOR_STEALTH_CARD_BG = 0xD909090D.toInt()
        private val COLOR_CARD_STROKE = VelumViewColors.DARK_STROKE
        private val COLOR_STEALTH_STROKE = 0x1AFFFFFF
        private val COLOR_OVERLAY_PILL = 0x8A09090B.toInt()
        private val COLOR_STEALTH_CHIP_BG = 0x33FFFFFF
        private val COLOR_PAUSE_BG = 0x3DFFFFFF
        private val COLOR_TEXT = VelumViewColors.DARK_TEXT
        private val COLOR_TEXT_DIM = VelumViewColors.DARK_TEXT_DIM
        private val COLOR_AMBER = VelumViewColors.AMBER
        private val COLOR_CRIMSON = VelumViewColors.CRIMSON
        private val COLOR_OBSIDIAN = VelumViewColors.OBSIDIAN
        private val COLOR_WHITE = VelumViewColors.WHITE

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, FloatingCameraService::class.java)
                .setAction(ACTION_SHOW)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        /**
         * Requests graceful teardown via ACTION_STOP so any active recording can
         * finalize and save before the service stops.
         */
        fun requestStop(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, FloatingCameraService::class.java)
                .setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
                .onFailure {
                    runCatching { context.stopService(Intent(context, FloatingCameraService::class.java)) }
                }
        }
    }
}
