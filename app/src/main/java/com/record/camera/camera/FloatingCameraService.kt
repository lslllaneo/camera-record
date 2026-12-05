package com.record.camera.camera

import android.Manifest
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
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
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
 * Always-on-top floating camera window.
 *
 * UX contract:
 *  - opens docked (partially hidden) against a screen edge
 *  - tap the tab or swipe it towards the middle to expand the full panel
 *  - panel can be dragged around; releasing near an edge (or being idle for a
 *    while) docks it back to the edge
 *  - panel offers photo / video capture and long-press burst capture
 *
 * The window owns CameraX while active, so the Activity must not rebind
 * (CameraSessionManager.isBoundToOverlay guards that).
 */
class FloatingCameraService : LifecycleService() {

    private val app: VelumApplication get() = application as VelumApplication
    private val sessionManager: CameraSessionManager get() = app.cameraSessionManager
    private val repository get() = app.repository

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager

    private var layoutParams: WindowManager.LayoutParams? = null
    private var rootView: FrameLayout? = null
    private var tabView: View? = null
    private var tabLine: View? = null
    private var panelView: View? = null
    private var previewView: PreviewView? = null
    private var previewSurface: Preview.SurfaceProvider? = null
    private var statusText: TextView? = null
    private var modeChip: TextView? = null
    private var shutterOuter: FrameLayout? = null
    private var shutterInner: View? = null

    private var expanded = false
    private var dockSide = SIDE_LEFT
    private var isBursting = false
    private var burstCount = 0
    private var burstJob: Job? = null
    private var burstHoldArmed = false
    private var burstStartedByHold = false
    private var pendingTeardown = false
    private var teardownCompleted = false
    private var startedForeground = false
    private var lastNotificationKey: String = ""
    private var lineShowsRecording = false

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(NotificationManager::class.java)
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
            ACTION_TOGGLE_PAUSE -> sessionManager.togglePauseRecording()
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
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        burstJob?.cancel()
        scope.cancel()
        forceTeardown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------- setup

    private fun showOverlay() {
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

        startForegroundNow()
        buildOverlayViews()
        if (rootView == null) return

        sessionManager.bindForOverlay(this) { ready ->
            Log.i(TAG, "overlay bind ready=$ready")
            if (!ready) {
                toast("悬浮相机启动失败")
                teardown()
                return@bindForOverlay
            }
            render(sessionManager.state.value)
        }
    }

    private fun buildOverlayViews() {
        val tab = buildTab()
        val panel = buildPanel()
        val root = FrameLayout(this).apply {
            addView(tab)
            addView(panel)
        }

        dockSide = SIDE_LEFT
        val params = WindowManager.LayoutParams(
            tabWidthPx,
            tabHeightPx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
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
        panel.visibility = View.GONE
        tab.visibility = View.VISIBLE

        updateTabLineGravity()
        applyDockedParams(params, centerY = physicalRect().centerY())
        runCatching { windowManager.addView(root, params) }
            .onFailure {
                toast("无法显示悬浮窗")
                teardown()
                return
            }

        previewSurface?.let { sessionManager.attachPreviewSurface(it) }
        render(sessionManager.state.value)
    }

    private fun buildTab(): View {
        val tab = FrameLayout(this).apply {
            background = null
            contentDescription = "悬浮相机：点击展开"
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Docked state only leaves a thin vertical line at the screen edge.
        val line = View(this).apply {
            background = lineDrawable(recording = false)
            layoutParams = FrameLayout.LayoutParams(dp(TAB_LINE_WIDTH_DP), dp(TAB_LINE_HEIGHT_DP)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
            }
        }
        tab.addView(line)
        tabLine = line

        attachTabGestures(tab)
        return tab
    }

    private fun updateTabLineGravity() {
        val line = tabLine ?: return
        val lp = line.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.gravity = Gravity.CENTER_VERTICAL or
            if (dockSide == SIDE_LEFT) Gravity.START else Gravity.END
        line.layoutParams = lp
    }

    private fun attachTabGestures(tab: View) {
        var downRawX = 0f
        var downRawY = 0f
        var startY = 0
        var dragging = false
        var expanding = false

        tab.setOnTouchListener { _, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startY = lp.y
                    dragging = false
                    expanding = false
                }

                MotionEvent.ACTION_MOVE -> {
                    if (expanding) return@setOnTouchListener true
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    val inward = if (dockSide == SIDE_LEFT) dx else -dx

                    // Swiping towards the middle expands the panel.
                    if (inward > dp(20f) && abs(dy) < dp(28f)) {
                        expanding = true
                        expand()
                        return@setOnTouchListener true
                    }

                    // Otherwise dragging the line moves it along the edge.
                    if (abs(dy) > dp(8f)) {
                        dragging = true
                        lp.y = startY + dy.toInt()
                        clampDockedY(lp)
                        applyLayoutParams()
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!expanding && !dragging) expand()
                }
            }
            true
        }
    }

    private fun buildPanel(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18f).toFloat()
                setColor(COLOR_CARD_BG)
                setStroke(dp(1f).coerceAtLeast(1), COLOR_CARD_STROKE)
            }
            elevation = dp(14f).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // --- drag handle row ------------------------------------------------
        val handleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), 0, dp(2f), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(34f)
            )
        }

        handleRow.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_float_drag)
                setColorFilter(COLOR_TEXT_DIM)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                layoutParams = LinearLayout.LayoutParams(dp(16f), ViewGroup.LayoutParams.MATCH_PARENT)
            }
        )

        val status = TextView(this).apply {
            textSize = 11f
            setTextColor(COLOR_TEXT)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setText("照片 · 长按连拍")
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        handleRow.addView(status)
        statusText = status

        handleRow.addView(iconButton(R.drawable.ic_float_dock) { dock() })
        handleRow.addView(iconButton(R.drawable.ic_float_close) { teardown() })

        attachPanelDrag(handleRow)

        // --- preview --------------------------------------------------------
        val previewWrapper = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { setMargins(dp(8f), dp(1f), dp(8f), 0) }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(14f).toFloat())
                }
            }
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(14f).toFloat()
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
        attachPanelDrag(previewWrapper)

        // --- bottom controls ------------------------------------------------
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(12f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(62f)
            )
        }

        val chip = TextView(this).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setText("照片")
            isClickable = true
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            background = pillDrawable(COLOR_AMBER)
            setTextColor(COLOR_OBSIDIAN)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                toggleCaptureMode()
                performHapticFeedback()
            }
        }
        modeChip = chip

        val outer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(54f), dp(54f)).apply {
                marginStart = dp(6f)
                marginEnd = dp(6f)
            }
            background = ringDrawable(COLOR_WHITE)
        }
        val inner = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(38f), dp(38f), Gravity.CENTER)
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
            setPadding(dp(7f), dp(7f), dp(7f), dp(7f))
            layoutParams = LinearLayout.LayoutParams(dp(36f), dp(36f))
            contentDescription = "切换摄像头"
            setOnClickListener {
                switchLens()
                performHapticFeedback()
            }
        }

        controls.addView(chip)
        controls.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(outer)
        controls.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(flip)

        card.addView(handleRow)
        card.addView(previewWrapper)
        card.addView(controls)
        return card
    }

    private fun iconButton(iconRes: Int, onClick: () -> Unit): ImageView {
        return ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(COLOR_TEXT_DIM)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(dp(28f), dp(28f))
            setOnClickListener { onClick() }
        }
    }

    private fun attachPanelDrag(handle: View) {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        handle.setOnTouchListener { _, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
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
                    if (abs(dx) > dp(4f) || abs(dy) > dp(4f)) moved = true
                    if (moved) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        clampPanel(lp)
                        applyLayoutParams()
                        resetAutoHide()
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) dockIfNearEdge()
                    resetAutoHide()
                    true
                }

                else -> false
            }
        }
    }

    private fun attachShutterGestures(shutter: View) {
        shutter.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    burstHoldArmed = true
                    burstStartedByHold = false
                    shutter.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                    shutter.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    handler.postDelayed(burstHoldRunnable, BURST_HOLD_MS)
                    resetAutoHide()
                    true
                }

                MotionEvent.ACTION_UP -> {
                    shutter.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    burstHoldArmed = false
                    handler.removeCallbacks(burstHoldRunnable)
                    if (burstStartedByHold) stopBurst() else onShutterTap()
                    burstStartedByHold = false
                    resetAutoHide()
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    shutter.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    burstHoldArmed = false
                    handler.removeCallbacks(burstHoldRunnable)
                    if (burstStartedByHold) stopBurst()
                    burstStartedByHold = false
                    true
                }

                else -> true
            }
        }
    }

    // ------------------------------------------------------------- interaction

    private fun onShutterTap() {
        val state = sessionManager.state.value
        if (state.isStartingRecording) return

        if (state.captureMode == CaptureMode.VIDEO) {
            if (state.isRecording) {
                sessionManager.stopRecording()
            } else {
                sessionManager.startOverlayRecording(
                    hasAudioPermission = hasAudioPermission(),
                    onTickNotification = { _, _ -> render(sessionManager.state.value) },
                    onRecordingFinished = { onOverlayRecordingFinished() }
                )
            }
            return
        }

        sessionManager.captureSinglePhoto { ok ->
            if (!ok) toast("拍照失败，请重试")
        }
    }

    private fun onOverlayRecordingFinished() {
        if (pendingTeardown) {
            forceTeardown()
            return
        }
        render(sessionManager.state.value)
        updateNotification()
        resetAutoHide()
    }

    private fun toggleCaptureMode() {
        val state = sessionManager.state.value
        if (state.isRecording || state.isStartingRecording || isBursting) {
            toast("录制中无法切换模式")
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
            toast("录制中无法切换摄像头")
            return
        }
        sessionManager.toggleLensFacing()
        sessionManager.bindForOverlay(this) { ready ->
            if (!ready) toast("切换摄像头失败")
            render(sessionManager.state.value)
        }
    }

    // -------------------------------------------------------------------- burst

    private val burstHoldRunnable = Runnable {
        if (!burstHoldArmed) return@Runnable
        val state = sessionManager.state.value
        if (state.captureMode == CaptureMode.PHOTO && !state.isRecording && !state.isStartingRecording) {
            burstHoldArmed = false
            burstStartedByHold = true
            startBurst()
        }
    }

    private fun startBurst() {
        if (isBursting) return
        val state = sessionManager.state.value
        if (state.captureMode != CaptureMode.PHOTO ||
            state.isRecording || state.isStartingRecording
        ) {
            return
        }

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
                    repository.registerCapturedPhoto(file = file, burstGroupId = groupId)
                    render(sessionManager.state.value)
                }
            } finally {
                sessionManager.setBurstFlashOverride(disableFlash = false)
                isBursting = false
                if (captured > 1) {
                    toast("连拍完成，共 $captured 张已存入暗房")
                } else if (captured == 0) {
                    toast("连拍失败，请重试")
                }
                burstCount = 0
                render(sessionManager.state.value)
                resetAutoHide()
            }
        }
    }

    private fun stopBurst() {
        isBursting = false
    }

    // ------------------------------------------------------------------ layout

    private fun expand() {
        val lp = layoutParams ?: return
        if (expanded) {
            resetAutoHide()
            return
        }
        expanded = true
        applyExpandedParams(lp)
        applyLayoutParams()

        val panel = panelView ?: return
        val tab = tabView
        handler.removeCallbacks(autoHideRunnable)

        tab?.visibility = View.GONE
        panel.visibility = View.VISIBLE
        panel.animate().cancel()
        panel.alpha = 0f
        panel.scaleX = 0.92f
        panel.scaleY = 0.92f
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170).start()

        previewSurface?.let { sessionManager.attachPreviewSurface(it) }
        if (!sessionManager.isBoundToOverlay) {
            sessionManager.bindForOverlay(this) { ready ->
                if (!ready) toast("相机未就绪")
                render(sessionManager.state.value)
            }
        }
        resetAutoHide()
    }

    private fun dock() {
        val lp = layoutParams ?: return
        if (!expanded) return

        expanded = false
        handler.removeCallbacks(autoHideRunnable)
        if (isBursting) stopBurst()

        val rect = safeRect()
        dockSide = if (lp.x + panelWidthPx / 2 < (rect.left + rect.right) / 2) SIDE_LEFT else SIDE_RIGHT
        val centerY = lp.y + panelHeightPx / 2

        val panel = panelView
        val tab = tabView
        if (panel == null || tab == null) {
            applyDockedParams(lp, centerY)
            applyLayoutParams()
            return
        }

        panel.animate().cancel()
        panel.animate()
            .alpha(0f)
            .scaleX(0.9f)
            .scaleY(0.9f)
            .setDuration(130)
            .withEndAction {
                applyDockedParams(lp, centerY)
                applyLayoutParams()
                panel.visibility = View.GONE
                panel.alpha = 1f
                panel.scaleX = 1f
                panel.scaleY = 1f
                tab.visibility = View.VISIBLE
                tab.alpha = 0f
                tab.animate().alpha(1f).setDuration(140).start()
            }
            .start()
    }

    private fun dockIfNearEdge() {
        val lp = layoutParams ?: return
        val rect = safeRect()
        val threshold = dp(18f)
        when {
            lp.x <= rect.left + threshold -> dock()
            lp.x + panelWidthPx >= rect.right - threshold -> dock()
            else -> {
                clampPanel(lp)
                applyLayoutParams()
            }
        }
    }

    private fun applyExpandedParams(lp: WindowManager.LayoutParams) {
        val rect = safeRect()
        val centerY = lp.y + lp.height / 2
        lp.width = panelWidthPx
        lp.height = panelHeightPx
        lp.x = if (dockSide == SIDE_LEFT) rect.left else rect.right - panelWidthPx
        lp.y = (centerY - panelHeightPx / 2)
            .coerceIn(rect.top, (rect.bottom - panelHeightPx).coerceAtLeast(rect.top))
    }

    private fun applyDockedParams(lp: WindowManager.LayoutParams, centerY: Int?) {
        val physical = physicalRect()
        val center = centerY ?: (lp.y + lp.height / 2)
        lp.width = tabWidthPx
        lp.height = tabHeightPx
        // Flush against the edge: only the thin line stays visible.
        lp.x = if (dockSide == SIDE_LEFT) physical.left else physical.right - tabWidthPx
        lp.y = center - tabHeightPx / 2
        clampDockedY(lp)
        updateTabLineGravity()
    }

    private fun clampDockedY(lp: WindowManager.LayoutParams) {
        val rect = safeRect()
        lp.y = lp.y.coerceIn(rect.top, (rect.bottom - tabHeightPx).coerceAtLeast(rect.top))
    }

    private fun clampPanel(lp: WindowManager.LayoutParams) {
        val rect = safeRect()
        lp.x = lp.x.coerceIn(rect.left, (rect.right - panelWidthPx).coerceAtLeast(rect.left))
        lp.y = lp.y.coerceIn(rect.top, (rect.bottom - panelHeightPx).coerceAtLeast(rect.top))
    }

    private fun applyLayoutParams() {
        val root = rootView ?: return
        val lp = layoutParams ?: return
        runCatching { windowManager.updateViewLayout(root, lp) }
    }

    private val autoHideRunnable = Runnable {
        if (!expanded) return@Runnable
        if (isBursting) {
            resetAutoHide()
            return@Runnable
        }
        dock()
    }

    private fun resetAutoHide() {
        handler.removeCallbacks(autoHideRunnable)
        if (expanded) handler.postDelayed(autoHideRunnable, AUTO_HIDE_MS)
    }

    // ------------------------------------------------------------------ render

    private fun render(state: CameraSessionState) {
        statusText?.text = when {
            isBursting -> "连拍 ${burstCount} / $MAX_BURST_SHOTS"
            state.isStartingRecording -> "正在启动录像…"
            state.isRecording -> if (state.isPaused) {
                "已暂停 ${Formatters.formatDuration(state.recordingDurationMs)}"
            } else {
                "● ${Formatters.formatDuration(state.recordingDurationMs)}"
            }
            state.captureMode == CaptureMode.PHOTO -> "照片 · 长按连拍"
            else -> "录像模式"
        }

        val recordingLine = state.isRecording || state.isStartingRecording
        if (recordingLine != lineShowsRecording) {
            lineShowsRecording = recordingLine
            tabLine?.background = lineDrawable(recordingLine)
        }

        val chip = modeChip
        if (chip != null) {
            val video = state.captureMode == CaptureMode.VIDEO
            chip.text = if (video) "录像" else "照片"
            chip.background = pillDrawable(if (video) COLOR_CRIMSON else COLOR_AMBER)
            chip.setTextColor(if (video) COLOR_WHITE else COLOR_OBSIDIAN)
        }

        renderShutter(state)

        val key = "${state.isRecording}/${state.isPaused}/${state.recordingDurationMs / 1000}"
        if (key != lastNotificationKey) {
            lastNotificationKey = key
            updateNotification()
        }
    }

    private fun renderShutter(state: CameraSessionState) {
        val outer = shutterOuter ?: return
        val inner = shutterInner ?: return

        val video = state.captureMode == CaptureMode.VIDEO
        val recording = state.isRecording || state.isStartingRecording
        val stopShape = recording
        val size = if (stopShape) dp(24f) else dp(38f)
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
            shape = if (stopShape) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
            cornerRadius = if (stopShape) dp(7f).toFloat() else size / 2f
            setColor(color)
        }

        outer.background = ringDrawable(if (isBursting) COLOR_AMBER else COLOR_WHITE)
    }

    // ------------------------------------------------------------ notifications

    private fun startForegroundNow() {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (hasAudioPermission()) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) types else 0
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            type
        )
        startedForeground = true
        isRunning = true
    }

    private fun updateNotification() {
        if (!startedForeground) return
        runCatching { notificationManager.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val state = sessionManager.state.value
        val recording = state.isRecording || state.isStartingRecording
        val timeText = Formatters.formatDuration(state.recordingDurationMs)
        val title = when {
            state.isRecording && state.isPaused -> "悬浮相机 · 已暂停 $timeText"
            state.isRecording -> "悬浮相机 · 录像中 $timeText"
            state.isStartingRecording -> "悬浮相机 · 正在启动录像"
            else -> "悬浮相机已贴边隐藏"
        }
        val text = if (recording) {
            "点击回到 Velum，或在通知栏暂停 / 结束录像"
        } else {
            "点击屏幕边缘的相机图标，或向内滑动展开"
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
            val label = if (state.isPaused) "继续" else "暂停"
            builder.addAction(0, label, servicePendingIntent(11, ACTION_TOGGLE_PAUSE))
        }
        builder.addAction(0, "收起", servicePendingIntent(12, ACTION_DOCK))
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
            description = "保持悬浮相机在其他应用上层持续运行"
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    // ----------------------------------------------------------------- teardown

    private fun teardown() {
        handler.removeCallbacks(burstHoldRunnable)
        handler.removeCallbacks(autoHideRunnable)
        val state = sessionManager.state.value
        if (sessionManager.isBoundToOverlay && (state.isRecording || state.isStartingRecording)) {
            pendingTeardown = true
            sessionManager.stopRecording()
            handler.postDelayed({ forceTeardown() }, 2500L)
            return
        }
        forceTeardown()
    }

    private fun forceTeardown() {
        if (teardownCompleted) return
        teardownCompleted = true
        pendingTeardown = false
        burstJob?.cancel()
        burstJob = null
        isBursting = false
        handler.removeCallbacks(burstHoldRunnable)
        handler.removeCallbacks(autoHideRunnable)

        if (sessionManager.isBoundToOverlay && sessionManager.state.value.isRecording) {
            sessionManager.stopRecording()
        }

        previewSurface?.let { runCatching { sessionManager.detachPreviewSurface(it) } }
        previewSurface = null
        previewView = null
        statusText = null
        modeChip = null
        shutterOuter = null
        shutterInner = null
        tabLine = null
        tabView = null
        panelView = null

        rootView?.let { runCatching { windowManager.removeView(it) } }
        rootView = null
        layoutParams = null
        expanded = false

        sessionManager.unbindOverlayGracefully()

        if (startedForeground) {
            startedForeground = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isRunning = false
        stopSelf()
    }

    // ------------------------------------------------------------------ helpers

    private val density: Float get() = resources.displayMetrics.density
    private fun dp(value: Float): Int = (value * density + 0.5f).toInt()
    private val panelWidthPx: Int get() = dp(PANEL_WIDTH_DP)
    private val panelHeightPx: Int get() = dp(PANEL_HEIGHT_DP)
    private val tabWidthPx: Int get() = dp(TAB_WIDTH_DP)
    private val tabHeightPx: Int get() = dp(TAB_HEIGHT_DP)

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

    private fun lineDrawable(recording: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(TAB_LINE_WIDTH_DP / 2f).toFloat()
        setColor(if (recording) COLOR_CRIMSON else COLOR_LINE)
    }

    private fun ringDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.TRANSPARENT)
        setStroke(dp(3f).coerceAtLeast(1), color)
    }

    private fun View.performHapticFeedback() {
        runCatching { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    }

    private fun toast(message: String) {
        runCatching { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        private const val TAG = "VelumOverlay"

        const val ACTION_SHOW = "com.record.camera.overlay.SHOW"
        const val ACTION_DOCK = "com.record.camera.overlay.DOCK"
        const val ACTION_TOGGLE_PAUSE = "com.record.camera.overlay.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.record.camera.overlay.STOP"

        private const val SIDE_LEFT = 0
        private const val SIDE_RIGHT = 1

        private const val MAX_BURST_SHOTS = 30
        private const val BURST_HOLD_MS = 300L
        private const val AUTO_HIDE_MS = 8000L

        private const val PANEL_WIDTH_DP = 184f
        private const val PANEL_HEIGHT_DP = 320f
        private const val TAB_WIDTH_DP = 22f
        private const val TAB_HEIGHT_DP = 84f
        private const val TAB_LINE_WIDTH_DP = 4f
        private const val TAB_LINE_HEIGHT_DP = 56f

        private const val CHANNEL_ID = "velum_floating_channel"
        private const val NOTIFICATION_ID = 1002

        private val COLOR_CARD_BG = 0xF2101016.toInt()
        private val COLOR_CARD_STROKE = 0x26FFFFFF
        private val COLOR_LINE = 0x99FFFFFF.toInt()
        private val COLOR_TEXT = 0xFFF4F4F5.toInt()
        private val COLOR_TEXT_DIM = 0xB3FFFFFF.toInt()
        private val COLOR_AMBER = 0xFFF59E0B.toInt()
        private val COLOR_CRIMSON = 0xFFEF4444.toInt()
        private val COLOR_OBSIDIAN = 0xFF09090B.toInt()
        private val COLOR_WHITE = 0xFFFFFFFF.toInt()

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            // Intentionally no `isRunning` early return: the static flag can go stale if
            // the service was killed by the system, and re-delivering ACTION_SHOW is
            // harmless (it simply expands an already visible overlay).
            val intent = Intent(context, FloatingCameraService::class.java)
                .setAction(ACTION_SHOW)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun requestStop(context: Context) {
            if (!isRunning) return
            runCatching { context.stopService(Intent(context, FloatingCameraService::class.java)) }
        }
    }
}
