package com.record.camera.camera

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.record.camera.MainActivity
import com.record.camera.R
import com.record.camera.VelumApplication
import com.record.camera.util.Formatters
import com.record.camera.util.hasAudioPermission
import com.record.camera.util.hasCameraPermission
import com.record.camera.util.openMainApp
import com.record.camera.util.showShortToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Always-on-top floating camera window supporting Stealth Mode (default docked edge bar)
 * and Standard PiP Mode in one engine.
 *
 * View hierarchy, window geometry, and touch gesture state machines live in
 * [FloatingOverlayViews], [FloatingWindowLayout], and [FloatingTouchControllers].
 */
class FloatingCameraService : LifecycleService() {

    private val app: VelumApplication get() = application as VelumApplication
    private val sessionManager: CameraSessionManager get() = app.cameraSessionManager

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private lateinit var prefs: FloatingCameraPrefs
    private lateinit var haptics: FloatingHaptics
    private lateinit var windowLayout: FloatingWindowLayout
    private var touchSlopPx: Int = 18

    private var layoutParams: WindowManager.LayoutParams? = null
    private var views: FloatingOverlayViews? = null
    private var tabGestureHandle: FloatingTouchControllers.CancellableGesture? = null
    private var shutterGestureHandle: FloatingTouchControllers.CancellableGesture? = null

    // Mode & UI state
    private var isStealthMode = true
    private var isLargePanel = false
    private var expanded = false
    private var dockSide = FloatingCameraPrefs.SIDE_RIGHT

    // Capture & lifecycle state
    private var isCapturingSingle = false
    private var isBursting = false
    private var burstCount = 0
    private var burstJob: Job? = null
    private var transientStatus: String? = null
    private var isCameraBinding = false
    private val pendingCameraActions = mutableListOf<(Boolean) -> Unit>()

    private var keyBridgeBound = false
    private var volumeKeyShortcutEnabled = false
    private var volumeDownHeld = false
    private var volumeDownPressedAt = 0L
    private var volumeUpHeld = false
    private var volumeUpPressedAt = 0L
    private val lowerVolume = Runnable { adjustSystemVolume(AudioManager.ADJUST_LOWER) }
    private val raiseVolume = Runnable { adjustSystemVolume(AudioManager.ADJUST_RAISE) }
    private var pendingExitApp = false
    private var pendingTeardown = false
    private var teardownCompleted = false
    private var startedForeground = false
    private var lastNotificationKey: String = ""

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(NotificationManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)
        prefs = FloatingCameraPrefs(this)
        haptics = FloatingHaptics(this)
        windowLayout = FloatingWindowLayout(this, windowManager, prefs)
        touchSlopPx = ViewConfiguration.get(this).scaledTouchSlop.coerceAtLeast(windowLayout.dp(6f))
        ServiceNotifications.ensureSilentChannel(
            notificationManager = notificationManager,
            channelId = CHANNEL_ID,
            name = "悬浮相机",
            description = "保持悬浮相机在其他应用上层运行",
            legacyChannelId = "velum_floating_channel"
        )

        scope.launch {
            sessionManager.state.collect { state ->
                if (views != null) render(state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_SHOW -> showOverlay()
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
                windowLayout.clampPanel(lp, isLargePanel)
            } else {
                windowLayout.applyDockedParams(lp, dockSide, isStealthMode, centerY = null)
            }
            applyLayoutParams()
            windowLayout.updateGestureExclusion(views?.tabView, expanded)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        windowLayout.cancelAnimations()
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
        if (views != null) {
            expand()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            showShortToast("需要“显示在其他应用上层”权限")
            stopSelf()
            return
        }
        if (!hasCameraPermission()) {
            showShortToast("请先授予相机权限")
            stopSelf()
            return
        }
        if (sessionManager.isBoundToRecordingService) {
            Log.w(TAG, "overlay blocked: recording service owns camera")
            showShortToast("后台录像进行中，无法开启悬浮相机")
            stopSelf()
            return
        }
        if (sessionManager.isBoundToAutoCaptureService) {
            Log.w(TAG, "overlay blocked: auto capture owns camera")
            showShortToast("自动盲拍运行中，请先停止")
            stopSelf()
            return
        }

        isStealthMode = true
        dockSide = prefs.dockSide
        isLargePanel = prefs.isLargePanel
        startForegroundNow()
        buildOverlayViews()
        if (views == null) return
        if (app.appSettings.state.value.floatingVolumeKeyShortcut) {
            if (FloatingKeyAccessibilityService.isEnabled(this)) {
                val intent = Intent(this, FloatingKeyBridgeService::class.java)
                keyBridgeBound = bindService(intent, keyConnection, BIND_AUTO_CREATE)
            } else {
                showShortToast("请在系统无障碍设置中开启 Velum 音量键快捷操作后重新打开悬浮窗")
            }
        }

        ensureCameraBound { ready ->
            if (!ready) {
                showShortToast("悬浮相机启动失败")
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
        val overlay = FloatingOverlayViews(
            context = this,
            callbacks = object : FloatingOverlayViews.Callbacks {
                override fun onClose() {
                    haptics.uiTap()
                    teardown()
                }

                override fun onDock() {
                    haptics.uiTap()
                    dock()
                }

                override fun onCycleZoom() {
                    haptics.uiTap()
                    sessionManager.cycleQuickZoom()
                    resetAutoHide()
                }

                override fun onToggleOptions() {
                    haptics.uiTap()
                    views?.let { it.setOptionsMenuOpen(!it.isOptionsMenuOpen) }
                    resetAutoHide()
                }

                override fun onToggleStealth() {
                    haptics.uiTap()
                    toggleStealthMode(fromNotification = false)
                    resetAutoHide()
                }

                override fun onCycleAlpha() {
                    haptics.uiTap()
                    prefs.cycleStealthAlpha()
                    syncPanelStyle()
                    resetAutoHide()
                }

                override fun onToggleSize() {
                    haptics.uiTap()
                    togglePanelSize()
                    syncPanelStyle()
                }

                override fun onStartAutoCapture() {
                    views?.setOptionsMenuOpen(false)
                    startAutoCaptureFromOverlay()
                }

                override fun onOpenMainApp() {
                    haptics.uiTap()
                    views?.setOptionsMenuOpen(false)
                    openMainApp()
                }

                override fun onBottomLeftTap() {
                    haptics.uiTap()
                    views?.setOptionsMenuOpen(false)
                    onBottomLeftChipTap()
                    resetAutoHide()
                }

                override fun onSwitchLens() {
                    haptics.uiTap()
                    views?.setOptionsMenuOpen(false)
                    switchLens()
                    views?.renderDockMenu(
                        sessionManager.state.value.captureMode,
                        lensLabel()
                    )
                    resetAutoHide()
                }

                override fun onSelectCaptureMode(mode: CaptureMode) {
                    val state = sessionManager.state.value
                    if (state.isRecording || state.isStartingRecording || isBursting) {
                        showShortToast("拍摄中无法切换模式")
                        return
                    }
                    sessionManager.setCaptureMode(mode)
                    if (mode == CaptureMode.AUDIO) {
                        sessionManager.unbindOverlay(triggerHandback = false)
                    }
                    views?.renderDockMenu(mode, lensLabel())
                    render(sessionManager.state.value)
                    haptics.uiTap()
                }

                override fun onCycleCaptureMode() {
                    val next = when (sessionManager.state.value.captureMode) {
                        CaptureMode.PHOTO -> CaptureMode.VIDEO
                        CaptureMode.VIDEO -> CaptureMode.AUDIO
                        CaptureMode.AUDIO -> CaptureMode.PHOTO
                    }
                    onSelectCaptureMode(next)
                }

                override fun onOpenPanel() {
                    views?.setDockMenuOpen(false)
                    expand()
                    haptics.uiTap()
                }
            }
        )

        val params = windowLayout.createWindowParams(isStealthMode)
        layoutParams = params
        views = overlay

        attachAllGestures(overlay)
        overlay.setDockMenuSideProvider { dockSide == FloatingCameraPrefs.SIDE_LEFT }
        overlay.setDockMenuSwipeHandler { closeDockMenu() }

        expanded = !isStealthMode
        if (expanded) {
            overlay.tabView.visibility = View.GONE
            overlay.panelView.visibility = View.VISIBLE
            windowLayout.applyExpandedParams(params, dockSide, isLargePanel)
        } else {
            overlay.panelView.visibility = View.GONE
            overlay.tabView.visibility = View.VISIBLE
            overlay.applyDockedVisuals(dockSide, isStealthMode, isRecordingActive())
            val safe = windowLayout.safeRect()
            val centerY = safe.top + (safe.height() * prefs.dockYFraction).toInt()
            windowLayout.applyDockedParams(params, dockSide, isStealthMode, centerY)
        }

        runCatching { windowManager.addView(overlay.rootView, params) }
            .onFailure {
                Log.w(TAG, "Failed to add floating window", it)
                showShortToast("无法显示悬浮窗")
                teardown()
                return
            }

        if (expanded) {
            sessionManager.attachPreviewSurface(overlay.previewSurface)
        }
        syncPanelStyle()
        render(sessionManager.state.value)
        windowLayout.updateGestureExclusion(overlay.tabView, expanded)

        if (!expanded && isStealthMode) {
            haptics.arrival()
            val settleMs = if (!prefs.hasShownStealthHint) 1600L else 1100L
            pulseStealthLine(FloatingOverlayViews.COLOR_WHITE, peakAlpha = 0.95f, settleMs = settleMs)
            if (!prefs.hasShownStealthHint) {
                prefs.hasShownStealthHint = true
                val shortcutHint = if (volumeKeyShortcutEnabled) " · 双击音量下键盲拍 · 同时按音量+/-退出" else ""
                showShortToast("右侧边缘条已就绪：向内滑展开 · 单击盲拍 · 长按连拍$shortcutHint")
            }
        }
    }

    private fun attachAllGestures(overlay: FloatingOverlayViews) {
        tabGestureHandle = FloatingTouchControllers.attachTabGestures(
            tab = overlay.tabView,
            handler = handler,
            touchSlopPx = touchSlopPx,
            swipeExpandPx = windowLayout.dp(24f),
            layoutParamsProvider = { layoutParams },
            isStealthModeProvider = { isStealthMode },
            dockSideProvider = { dockSide },
            onTouchDown = {
                cancelIdleCameraRelease()
                views?.showDockedPressFeedback(isStealthMode)
            },
            onTouchFeedbackReset = { views?.restoreDockedTouchVisual(isRecordingActive()) },
            onInwardSwipeExpand = {
                haptics.uiTap()
                openDockMenu()
            },
            onVerticalDrag = { lp, newY ->
                lp.y = newY
                windowLayout.clampDockedY(lp, isStealthMode)
                applyLayoutParams()
            },
            onVerticalDragEnded = { lp ->
                windowLayout.saveDockYFraction(lp, isStealthMode)
                scheduleIdleCameraRelease()
            },
            onLongPressTriggered = { onDockedLongPress() },
            onLongPressReleased = {
                if (isBursting) stopBurst(silent = isStealthMode)
                scheduleIdleCameraRelease()
            },
            onSingleTapBlindCapture = { performBlindSingleAction() },
            onStandardTapExpand = {
                haptics.uiTap()
                expand()
            },
            onCancelled = { wasLongPress ->
                if (wasLongPress && isBursting) stopBurst(silent = isStealthMode)
                scheduleIdleCameraRelease()
            }
        )

        val bindPanelDrag: (View, Boolean) -> Unit = { handle, allowFocus ->
            FloatingTouchControllers.attachPanelDrag(
                handle = handle,
                touchSlopPx = touchSlopPx,
                allowTapToFocus = allowFocus,
                layoutParamsProvider = { layoutParams },
                onDown = {
                    windowLayout.cancelAnimations()
                    resetAutoHide()
                },
                onMove = { lp, newX, newY ->
                    val physical = windowLayout.physicalRect()
                    val safe = windowLayout.safeRect()
                    val panelW = windowLayout.panelWidthPx(isLargePanel)
                    val panelH = windowLayout.panelHeightPx(isLargePanel)
                    val maxOverhang = panelW / 2
                    lp.x = newX.coerceIn(physical.left - maxOverhang, physical.right - panelW + maxOverhang)
                    lp.y = newY.coerceIn(safe.top, (safe.bottom - panelH).coerceAtLeast(safe.top))
                    applyLayoutParams()

                    val hidden = windowLayout.offscreenAmount(lp, isLargePanel)
                    val baseAlpha = if (isStealthMode) prefs.currentStealthAlpha() else 1f
                    views?.panelView?.alpha = if (hidden > panelW * FloatingWindowLayout.FLICK_DOCK_RATIO) {
                        (baseAlpha * 0.58f).coerceAtLeast(0.22f)
                    } else {
                        baseAlpha
                    }
                    resetAutoHide()
                },
                onReleased = { lp -> onPanelDragReleased(lp) },
                onTapPreview = { x, y ->
                    val currentViews = views ?: return@attachPanelDrag
                    if (currentViews.isOptionsMenuOpen) {
                        currentViews.setOptionsMenuOpen(false)
                    } else {
                        focusAt(x, y)
                    }
                },
                onInteractionEnd = { resetAutoHide() }
            )
        }
        bindPanelDrag(overlay.topBar, false)
        bindPanelDrag(overlay.previewWrapper, true)
        bindPanelDrag(overlay.controlsBar, false)

        shutterGestureHandle = FloatingTouchControllers.attachShutterGestures(
            shutter = overlay.shutterOuter,
            handler = handler,
            canStartBurst = {
                val state = sessionManager.state.value
                state.captureMode != CaptureMode.VIDEO && !state.isRecording && !state.isStartingRecording
            },
            onPressDown = {
                haptics.uiTap()
                resetAutoHide()
            },
            onBurstHoldTriggered = {
                ensureCameraBound { ready ->
                    if (ready) startBurst(silent = isStealthMode) else haptics.error()
                }
            },
            onBurstHoldReleased = { stopBurst(silent = isStealthMode) },
            onSingleTap = { onShutterTap() },
            onInteractionEnd = { resetAutoHide() }
        )
    }

    // ------------------------------------------------------------- interaction

    private fun onPanelDragReleased(lp: WindowManager.LayoutParams) {
        val safe = windowLayout.safeRect()
        val panelW = windowLayout.panelWidthPx(isLargePanel)
        val hiddenLeft = (safe.left - lp.x).coerceAtLeast(0)
        val hiddenRight = (lp.x + panelW - safe.right).coerceAtLeast(0)
        val dockThreshold = (panelW * FloatingWindowLayout.FLICK_DOCK_RATIO).toInt()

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
                syncPanelStyle()
                val centerX = lp.x + panelW / 2
                dockSide = if (centerX < (safe.left + safe.right) / 2) {
                    FloatingCameraPrefs.SIDE_LEFT
                } else {
                    FloatingCameraPrefs.SIDE_RIGHT
                }
                prefs.dockSide = dockSide
                val clampedX = lp.x.coerceIn(safe.left, (safe.right - panelW).coerceAtLeast(safe.left))
                if (clampedX != lp.x) {
                    windowLayout.animateWindowX(
                        lp = lp,
                        targetX = clampedX,
                        canContinue = { expanded && views != null },
                        onUpdate = { applyLayoutParams() }
                    )
                }
                windowLayout.saveExpandedYFraction(lp, isLargePanel)
            }
        }
    }

    // ------------------------------------------------------- hardware volume keys

    private val keyConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val receiver = Messenger(Handler(mainLooper) { message ->
                if (!keyBridgeBound) return@Handler true
                when (message.what) {
                    FloatingKeyBridgeService.STATUS -> onKeyConnectionChanged(message.arg1 == 1)
                    FloatingKeyBridgeService.KEY -> {
                        val event = message.obj as KeyEvent
                        onVolumeKeyEvent(event.keyCode, event.action, event.repeatCount, event.eventTime)
                    }
                }
                true
            })
            try {
                Messenger(binder).send(Message.obtain().apply { replyTo = receiver })
            } catch (_: RemoteException) {
                onKeyConnectionChanged(false)
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            onKeyConnectionChanged(false)
        }
    }

    private fun onKeyConnectionChanged(connected: Boolean) {
        volumeKeyShortcutEnabled = connected
        if (!connected) {
            cancelPendingVolumeKey()
            volumeDownHeld = false
            volumeUpHeld = false
        }
        updateNotification()
    }

    private fun onVolumeKeyEvent(keyCode: Int, action: Int, repeatCount: Int, eventTime: Long) {
        if (pendingTeardown || teardownCompleted || pendingExitApp) return
        val down = keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (action == KeyEvent.ACTION_UP) {
            if (down) {
                volumeDownHeld = false
            } else {
                volumeUpHeld = false
                if (handler.hasCallbacks(raiseVolume)) {
                    handler.removeCallbacks(raiseVolume)
                    raiseVolume.run()
                }
            }
            return
        }
        if (action != KeyEvent.ACTION_DOWN) return

        if (repeatCount > 0) {
            val adjust = if (down) lowerVolume else raiseVolume
            handler.removeCallbacks(adjust)
            adjust.run()
            return
        }

        if (down) {
            val previousPending = handler.hasCallbacks(lowerVolume)
            val interval = eventTime - volumeDownPressedAt
            handler.removeCallbacks(lowerVolume)
            volumeDownHeld = true
            volumeDownPressedAt = eventTime
            if (volumeUpHeld && eventTime - volumeUpPressedAt <= CHORD_WINDOW_MS) {
                triggerChordExit()
            } else if (previousPending && interval <= VOLUME_DOUBLE_TAP_MS) {
                performBlindSingleAction()
            } else {
                // A delayed main thread can leave an earlier single press queued.
                if (previousPending) lowerVolume.run()
                handler.postDelayed(lowerVolume, VOLUME_DOUBLE_TAP_MS)
            }
        } else {
            volumeUpHeld = true
            volumeUpPressedAt = eventTime
            if (volumeDownHeld && eventTime - volumeDownPressedAt <= CHORD_WINDOW_MS) {
                triggerChordExit()
            } else {
                handler.postDelayed(raiseVolume, CHORD_WINDOW_MS)
            }
        }
    }

    private fun adjustSystemVolume(direction: Int) {
        runCatching {
            audioManager.adjustVolume(direction, AudioManager.FLAG_SHOW_UI)
        }
    }

    private fun triggerChordExit() {
        pendingExitApp = true
        haptics.uiTap()
        exitFloatingAndApp()
    }

    private fun exitFloatingAndApp() {
        // Stop other background services gracefully so in-progress recordings are saved.
        if (AudioRecordingService.isRunning) AudioRecordingService.requestStop(this)
        if (AutoCaptureService.isRunning) AutoCaptureService.requestStop(this)
        if (CameraRecordingService.isRunning) CameraRecordingService.requestStop(this)
        // Close the app's task (MainActivity is usually moved to back while the overlay runs).
        MainActivity.finishTaskIfAlive()
        teardown()
    }

    private fun cancelPendingVolumeKey() {
        handler.removeCallbacks(lowerVolume)
        handler.removeCallbacks(raiseVolume)
    }

    private fun onDockedLongPress() {
        val state = sessionManager.state.value
        if (state.captureMode == CaptureMode.AUDIO) {
            toggleAudioRecording()
            return
        }
        if (state.captureMode == CaptureMode.VIDEO) {
            if (state.isRecording) {
                sessionManager.togglePauseRecording()
                haptics.recordingPaused()
                if (isStealthMode) pulseStealthLine(FloatingOverlayViews.COLOR_AMBER, 0.85f, 360L)
            } else if (!state.isStartingRecording) {
                startVideoCapture(silent = isStealthMode)
            }
            return
        }

        if (isStealthMode) {
            pulseStealthLine(FloatingOverlayViews.COLOR_AMBER, 0.85f, 360L)
            ensureCameraBound { ready ->
                if (ready) startBurst(silent = true) else haptics.error()
            }
        } else {
            performBlindSingleAction()
        }
    }

    private fun performBlindSingleAction() {
        val state = sessionManager.state.value
        if (state.isStartingRecording) return

        if (state.captureMode == CaptureMode.AUDIO) {
            toggleAudioRecording()
            return
        }

        if (state.captureMode == CaptureMode.VIDEO) {
            if (state.isRecording) sessionManager.stopRecording() else startVideoCapture(silent = isStealthMode)
            return
        }

        if (isCapturingSingle) return
        if (isStealthMode) {
            pulseStealthLine(FloatingOverlayViews.COLOR_AMBER, 0.85f, 320L)
        }
        captureSinglePhoto(silent = isStealthMode)
    }

    private fun focusAt(x: Float, y: Float) {
        val pv = views?.previewView ?: return
        if (pv.width <= 0 || pv.height <= 0) return
        val point = pv.meteringPointFactory.createPoint(x, y)
        sessionManager.triggerFocusAndMetering(point)
        haptics.uiTap()
        views?.showFocusRing(x, y, isStealthMode)
    }

    private fun onShutterTap() {
        val state = sessionManager.state.value
        if (state.isStartingRecording) return

        if (state.captureMode == CaptureMode.AUDIO) {
            toggleAudioRecording()
            return
        }

        if (state.captureMode == CaptureMode.VIDEO) {
            if (state.isRecording) sessionManager.stopRecording() else startVideoCapture(silent = isStealthMode)
            return
        }

        if (isCapturingSingle) return
        captureSinglePhoto(silent = isStealthMode)
    }

    private fun toggleAudioRecording() {
        val audioState = app.audioRecordingManager.state.value
        if (audioState.isRecording || audioState.isStarting || AudioRecordingService.isRunning) {
            AudioRecordingService.requestStop(this)
        } else if (hasAudioPermission()) {
            app.audioRecordingManager.startBackgroundRecording()
        } else {
            showShortToast("请先授予麦克风权限")
        }
    }

    private fun captureSinglePhoto(silent: Boolean) {
        isCapturingSingle = true
        ensureCameraBound { ready ->
            if (!ready) {
                isCapturingSingle = false
                haptics.error()
                if (!silent) showShortToast("相机未就绪，请重试")
                return@ensureCameraBound
            }
            if (!silent && expanded) {
                views?.flashShutterOverlay()
            }
            sessionManager.captureSinglePhoto { ok ->
                isCapturingSingle = false
                if (ok) {
                    haptics.photoSaved()
                    showTransientStatus(if (isStealthMode) "✓" else "已保存")
                } else {
                    haptics.error()
                    if (!silent) showShortToast("拍照失败，请重试")
                }
                if (!expanded) scheduleIdleCameraRelease()
            }
        }
    }

    private fun startVideoCapture(silent: Boolean) {
        if (AudioRecordingService.isRunning) {
            haptics.error()
            if (!silent) showShortToast("录音进行中，请先停止录音")
            return
        }
        cancelIdleCameraRelease()
        ensureCameraBound { ready ->
            if (!ready) {
                haptics.error()
                if (!silent) showShortToast("无法启动录像")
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
                            pulseStealthLine(FloatingOverlayViews.COLOR_CRIMSON, 0.9f, 500L)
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
            if (!isStealthMode) showShortToast("拍摄中无法切换模式")
            return
        }
        sessionManager.setCaptureMode(
            if (state.captureMode == CaptureMode.VIDEO) CaptureMode.PHOTO else CaptureMode.VIDEO
        )
        render(sessionManager.state.value)
    }

    private fun switchLens() {
        val state = sessionManager.state.value
        if (state.isRecording || state.isStartingRecording || isBursting) {
            if (!isStealthMode) showShortToast("录制中无法切换摄像头")
            return
        }
        sessionManager.toggleLensFacing()
        isCameraBinding = true
        sessionManager.bindForOverlay(this, hasVisiblePreview = expanded) { ready ->
            isCameraBinding = false
            if (ready && expanded) {
                views?.previewSurface?.let { sessionManager.attachPreviewSurface(it) }
            } else if (!ready) {
                haptics.error()
                if (!isStealthMode) showShortToast("切换摄像头失败")
            }
            render(sessionManager.state.value)
        }
    }

    private fun toggleStealthMode(fromNotification: Boolean) {
        isStealthMode = !isStealthMode
        syncPanelStyle()
        views?.applyDockedVisuals(dockSide, isStealthMode, isRecordingActive())

        if (!expanded) {
            layoutParams?.let { lp ->
                windowLayout.applyDockedParams(lp, dockSide, isStealthMode, centerY = null)
                applyLayoutParams()
                windowLayout.updateGestureExclusion(views?.tabView, expanded = false)
            }
            if (isStealthMode) {
                pulseStealthLine(FloatingOverlayViews.COLOR_WHITE, 0.85f, 700L)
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
        windowLayout.applyExpandedParams(lp, dockSide, isLargePanel)
        applyLayoutParams()
        resetAutoHide()
    }

    private fun startAutoCaptureFromOverlay() {
        val state = sessionManager.state.value
        if (state.isRecording || state.isStartingRecording || isBursting) {
            if (!isStealthMode) showShortToast("请先结束当前拍摄")
            return
        }
        // Release overlay camera ownership first, start AutoCaptureService while overlay
        // window is still visible (Android 14/15 FGS exemption), then tear down overlay cleanly.
        sessionManager.unbindOverlay(triggerHandback = false)
        AutoCaptureService.start(this)
        forceTeardown(skipCameraUnbind = true)
    }

    // -------------------------------------------------------------------- burst

    private fun startBurst(silent: Boolean) {
        if (isBursting) return
        val state = sessionManager.state.value
        if (state.captureMode == CaptureMode.VIDEO || state.isRecording || state.isStartingRecording) return

        cancelIdleCameraRelease()
        isBursting = true
        burstCount = 0

        burstJob = scope.launch {
            var captured = 0
            try {
                captured = sessionManager.captureBurstSequence(
                    shouldContinue = { isActive && isBursting },
                    onFrameCaptured = { count ->
                        burstCount = count
                        haptics.burstTick()
                        render(sessionManager.state.value)
                    }
                )
            } finally {
                isBursting = false
                if (captured > 0) {
                    haptics.photoSaved()
                    showTransientStatus(if (isStealthMode) "✓$captured" else "连拍 $captured 张")
                    if (!silent && captured > 1) {
                        showShortToast("连拍完成，共 $captured 张已存入暗房")
                    }
                } else {
                    haptics.error()
                    if (!silent) showShortToast("连拍失败，请重试")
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
            views?.restoreDockedTouchVisual(isRecordingActive())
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
                views?.previewSurface?.let { sessionManager.attachPreviewSurface(it) }
            }
            actions.forEach { it(ready) }
        }
    }

    private val idleCameraReleaseRunnable = Runnable {
        val state = sessionManager.state.value
        if (expanded || isBursting || state.isRecording || state.isStartingRecording) return@Runnable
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

    // ----------------------------------------------------------- expand / dock

    private fun expand() {
        val lp = layoutParams ?: return
        val overlay = views ?: return
        if (expanded) {
            resetAutoHide()
            return
        }
        tabGestureHandle?.cancelPending()
        cancelIdleCameraRelease()
        handler.removeCallbacks(autoHideRunnable)

        expanded = true
        windowLayout.applyExpandedParams(lp, dockSide, isLargePanel)
        applyLayoutParams()

        overlay.tabView.visibility = View.GONE
        windowLayout.updateGestureExclusion(overlay.tabView, expanded = true)

        val targetAlpha = if (isStealthMode) prefs.currentStealthAlpha() else 1f
        overlay.panelView.visibility = View.VISIBLE
        overlay.panelView.animate().cancel()
        overlay.panelView.alpha = 0f
        overlay.panelView.scaleX = 0.92f
        overlay.panelView.scaleY = 0.92f
        overlay.panelView.animate().alpha(targetAlpha).scaleX(1f).scaleY(1f).setDuration(160).start()

        sessionManager.attachPreviewSurface(overlay.previewSurface)
        ensureCameraBound { ready ->
            if (!ready && !isStealthMode) showShortToast("相机未就绪")
            render(sessionManager.state.value)
        }
        updateNotification()
        resetAutoHide()
    }

    private fun openDockMenu() {
        val lp = layoutParams ?: return
        val overlay = views ?: return
        if (expanded) return
        tabGestureHandle?.cancelPending()
        cancelIdleCameraRelease()
        handler.removeCallbacks(autoHideRunnable)
        overlay.setDockMenuOpen(true)
        overlay.renderDockMenu(sessionManager.state.value.captureMode, lensLabel())
        windowLayout.applyDockMenuParams(lp, dockSide, lp.y + lp.height / 2)
        applyLayoutParams()
        resetAutoHide()
    }

    private fun lensLabel(): String {
        return if (sessionManager.state.value.lensFacing ==
            androidx.camera.core.CameraSelector.LENS_FACING_FRONT
        ) "前摄" else "后摄"
    }

    private fun closeDockMenu() {
        val lp = layoutParams ?: return
        val overlay = views ?: return
        if (overlay.dockMenu.visibility != View.VISIBLE) return
        overlay.setDockMenuOpen(false)
        windowLayout.applyDockedParams(lp, dockSide, isStealthMode, lp.y + lp.height / 2)
        applyLayoutParams()
    }

    private fun dock() {
        val lp = layoutParams ?: return
        if (!expanded) return

        windowLayout.cancelAnimations()
        expanded = false
        views?.setDockMenuOpen(false)
        views?.setOptionsMenuOpen(false)
        handler.removeCallbacks(autoHideRunnable)
        if (isBursting) stopBurst(silent = isStealthMode)

        val safe = windowLayout.safeRect()
        val panelH = windowLayout.panelHeightPx(isLargePanel)
        val centerY = (lp.y + panelH / 2).coerceIn(safe.top, safe.bottom)
        windowLayout.saveDockYFractionFromCenter(centerY)

        val overlay = views
        if (overlay == null) {
            windowLayout.applyDockedParams(lp, dockSide, isStealthMode, centerY)
            applyLayoutParams()
            scheduleIdleCameraRelease()
            updateNotification()
            return
        }

        overlay.panelView.animate().cancel()
        overlay.panelView.animate()
            .alpha(0f)
            .scaleX(0.9f)
            .scaleY(0.9f)
            .setDuration(120)
            .withEndAction {
                // Detach Preview surface before hiding PreviewView so CameraX doesn't
                // stall subsequent blind captures waiting on a GONE TextureView.
                sessionManager.detachPreviewSurface(overlay.previewSurface)
                overlay.applyDockedVisuals(dockSide, isStealthMode, isRecordingActive())
                windowLayout.applyDockedParams(lp, dockSide, isStealthMode, centerY)
                applyLayoutParams()
                overlay.panelView.visibility = View.GONE
                syncPanelStyle()
                overlay.panelView.scaleX = 1f
                overlay.panelView.scaleY = 1f

                overlay.tabView.visibility = View.VISIBLE
                overlay.tabView.alpha = 0f
                overlay.tabView.animate().alpha(1f).setDuration(120).withEndAction {
                    windowLayout.updateGestureExclusion(overlay.tabView, expanded = false)
                }.start()
                scheduleIdleCameraRelease()
                updateNotification()
            }
            .start()
    }

    private val autoHideRunnable = Runnable {
        if (!expanded || !isStealthMode) return@Runnable
        val state = sessionManager.state.value
        if (isBursting || state.isRecording || state.isStartingRecording) return@Runnable
        dock()
    }

    private fun resetAutoHide() {
        handler.removeCallbacks(autoHideRunnable)
        val state = sessionManager.state.value
        if (expanded && isStealthMode && !state.isRecording && !state.isStartingRecording && !isBursting) {
            handler.postDelayed(autoHideRunnable, STEALTH_AUTO_HIDE_MS)
        }
    }

    // ------------------------------------------------------------------ render

    private fun syncPanelStyle() {
        val autoCfg = app.appSettings.state.value
        views?.applyPanelVisualStyle(
            isStealthMode = isStealthMode,
            isLargePanel = isLargePanel,
            stealthAlpha = prefs.currentStealthAlpha(),
            stealthAlphaLabel = prefs.currentStealthAlphaLabel(),
            autoIntervalSec = autoCfg.autoIntervalSec,
            autoShotsPerRound = autoCfg.autoShotsPerRound
        )
    }

    private fun render(state: CameraSessionState) {
        views?.render(
            state = state,
            isStealthMode = isStealthMode,
            isBursting = isBursting,
            burstCount = burstCount,
            transientStatus = transientStatus
        )
        val key = "$isStealthMode/$expanded/${state.isRecording}/${state.isPaused}/${state.recordingDurationMs / 1000}"
        if (key != lastNotificationKey) {
            lastNotificationKey = key
            updateNotification()
        }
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

    private fun pulseStealthLine(color: Int, peakAlpha: Float, settleMs: Long) {
        views?.pulseStealthLine(
            color = color,
            peakAlpha = peakAlpha,
            settleMs = settleMs,
            isStealthMode = isStealthMode,
            expanded = expanded,
            isRecordingActiveProvider = { isRecordingActive() }
        )
    }

    private fun applyLayoutParams() {
        val root = views?.rootView ?: return
        val lp = layoutParams ?: return
        runCatching { windowManager.updateViewLayout(root, lp) }
    }

    private fun isRecordingActive(): Boolean {
        val s = sessionManager.state.value
        return s.isRecording || s.isStartingRecording
    }

    // ------------------------------------------------------------ notifications

    private fun startForegroundNow() {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            ServiceNotifications.cameraForegroundServiceType(includeMic = hasAudioPermission())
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
            app.appSettings.state.value.floatingVolumeKeyShortcut && !volumeKeyShortcutEnabled ->
                "音量键服务未连接，可在系统无障碍设置中检查 Velum"
            isStealthMode -> if (volumeKeyShortcutEnabled) {
                "边缘条：双击音量下键盲拍 · 同时按音量+/-退出"
            } else {
                "边缘细条：向内滑展开 · 单击盲拍 · 长按连拍"
            }
            expanded -> "拖动预览区移位，甩出屏幕边缘贴边收起"
            else -> "点击屏幕边缘胶囊展开取景窗口"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_velum)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(ServiceNotifications.openMainAppPendingIntent(this, 10))

        if (state.isRecording) {
            val pauseLabel = if (state.isPaused) "继续" else "暂停"
            builder.addAction(0, pauseLabel, actionPendingIntent(11, ACTION_TOGGLE_PAUSE))
        } else {
            val expandLabel = if (expanded) "收起" else "展开"
            builder.addAction(0, expandLabel, actionPendingIntent(12, ACTION_TOGGLE_EXPAND))
        }

        val modeLabel = if (isStealthMode) "切标准" else "切隐蔽"
        builder.addAction(0, modeLabel, actionPendingIntent(14, ACTION_TOGGLE_STEALTH))
        builder.addAction(0, "关闭", actionPendingIntent(13, ACTION_STOP))
        return builder.build()
    }

    private fun actionPendingIntent(requestCode: Int, action: String) =
        ServiceNotifications.serviceActionPendingIntent(this, FloatingCameraService::class.java, requestCode, action)

    // ----------------------------------------------------------------- teardown

    private val forceTeardownRunnable = Runnable { forceTeardown() }

    private fun teardown() {
        cancelPendingVolumeKey()
        shutterGestureHandle?.cancelPending()
        tabGestureHandle?.cancelPending()
        handler.removeCallbacks(autoHideRunnable)
        handler.removeCallbacks(idleCameraReleaseRunnable)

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
        if (keyBridgeBound) {
            keyBridgeBound = false
            unbindService(keyConnection)
        }
        cancelPendingVolumeKey()
        teardownCompleted = true
        pendingTeardown = false
        windowLayout.cancelAnimations()
        shutterGestureHandle?.cancelPending()
        tabGestureHandle?.cancelPending()
        shutterGestureHandle = null
        tabGestureHandle = null
        burstJob?.cancel()
        burstJob = null
        volumeDownHeld = false
        volumeUpHeld = false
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

        views?.let { overlay ->
            runCatching { sessionManager.detachPreviewSurface(overlay.previewSurface) }
            runCatching { windowManager.removeView(overlay.rootView) }
        }
        views = null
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

    companion object {
        private const val TAG = "VelumOverlay"

        const val ACTION_SHOW = "com.record.camera.overlay.SHOW"
        const val ACTION_TOGGLE_EXPAND = "com.record.camera.overlay.TOGGLE_EXPAND"
        const val ACTION_TOGGLE_STEALTH = "com.record.camera.overlay.TOGGLE_STEALTH"
        const val ACTION_TOGGLE_PAUSE = "com.record.camera.overlay.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.record.camera.overlay.STOP"

        private const val VOLUME_DOUBLE_TAP_MS = 320L
        private const val CHORD_WINDOW_MS = 300L
        private const val STEALTH_AUTO_HIDE_MS = 15_000L
        private const val IDLE_CAMERA_RELEASE_MS = 180_000L

        private const val CHANNEL_ID = "velum_floating_channel_min"
        private const val NOTIFICATION_ID = 1002

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, FloatingCameraService::class.java)
                .setAction(ACTION_SHOW)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun requestStop(context: Context) {
            ServiceNotifications.requestStopService(
                context = context,
                serviceClass = FloatingCameraService::class.java,
                stopAction = ACTION_STOP,
                isRunning = isRunning
            )
        }
    }
}
