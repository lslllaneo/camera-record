package com.record.camera

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.record.camera.camera.AutoCaptureService
import com.record.camera.camera.CameraRecordingService
import com.record.camera.camera.FloatingCameraService
import com.record.camera.camera.QuickSettingsTiles
import com.record.camera.util.Formatters

/**
 * Top-anchored, Control Center style quick-action card launched by the Quick Settings Tile.
 *
 * Replaces [android.service.quicksettings.TileService.showDialog] (which can be dismissed on
 * shade collapse or hidden behind the lock screen on OEM skins like ColorOS/realme UI).
 *
 * Runs as a transparent [setShowWhenLocked] TOP Activity with zero Recents footprint, allowing:
 *  - Direct start/stop of blind capture and background recording even on the lock screen.
 *  - Reliable Android 14/15 camera/microphone foreground-service eligibility without a second hop.
 */
class TileMenuActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var pendingFinishRunnable: Runnable? = null
    private var rootScrim: FrameLayout? = null
    private var actionTaken = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        disableOpenTransition()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        }

        val root = buildUi()
        rootScrim = root
        setContentView(root)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (!actionTaken) {
            val root = buildUi()
            rootScrim = root
            setContentView(root)
        }
    }

    override fun onDestroy() {
        clearPendingFinish()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi(): FrameLayout {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager
        val state = sessionManager.state.value

        val autoRunning = AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService
        val recRunning = CameraRecordingService.isRunning ||
            sessionManager.isBoundToRecordingService ||
            state.isRecording ||
            state.isStartingRecording
        val floatRunning = FloatingCameraService.isRunning || sessionManager.isBoundToOverlay

        val statusSummary = when {
            recRunning -> {
                val t = Formatters.formatDuration(state.recordingDurationMs)
                if (state.isPaused) "录像暂停 $t" else "录像中 $t"
            }

            autoRunning -> {
                if (state.autoCapturedCount > 0) "盲拍 ${state.autoCapturedCount}张" else "盲拍中"
            }

            floatRunning -> "悬浮窗运行中"
            else -> "待命"
        }
        val statusColor = when {
            recRunning -> COLOR_CRIMSON
            autoRunning || floatRunning -> COLOR_AMBER
            else -> COLOR_TEXT_DIM
        }

        val scrim = FrameLayout(this).apply {
            setBackgroundColor(COLOR_SCRIM)
            alpha = 0f
            setOnClickListener { finishSilently() }
        }

        val screenWidth = resources.displayMetrics.widthPixels
        val cardWidth = (screenWidth - dp(28f)).coerceAtMost(dp(360f))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true // Prevent clicks on card body from dismissing via scrim
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22f).toFloat()
                setColor(COLOR_CARD_BG)
                setStroke(dp(1f).coerceAtLeast(1), COLOR_CARD_STROKE)
            }
            elevation = dp(12f).toFloat()
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            translationY = -dp(18f).toFloat()
            alpha = 0f
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(0f), dp(4f), dp(12f))
        }
        val titleView = TextView(this).apply {
            text = getString(R.string.tile_velum)
            setTextColor(COLOR_TEXT)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val statusView = TextView(this).apply {
            text = statusSummary
            setTextColor(statusColor)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        header.addView(titleView)
        header.addView(statusView)
        card.addView(header)

        // Row 1: 盲拍 | 后台录像
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10f)
            }
        }
        row1.addView(
            buildTileButton(
                iconRes = R.drawable.ic_tile_auto_capture,
                title = "盲拍",
                active = autoRunning,
                activeAccent = COLOR_AMBER,
                activeSub = "停止",
                marginEndPx = dp(10f)
            ) { onAutoCaptureClick() }
        )
        row1.addView(
            buildTileButton(
                iconRes = R.drawable.ic_tile_recording,
                title = "后台录像",
                active = recRunning,
                activeAccent = COLOR_CRIMSON,
                activeSub = "停止",
                marginEndPx = 0
            ) { onBackgroundRecordingClick() }
        )
        card.addView(row1)

        // Row 2: 悬浮窗 | 主界面
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        row2.addView(
            buildTileButton(
                iconRes = R.drawable.ic_tile_floating_camera,
                title = "悬浮窗",
                active = floatRunning,
                activeAccent = COLOR_AMBER,
                activeSub = "关闭",
                marginEndPx = dp(10f)
            ) { onFloatingCameraClick() }
        )
        row2.addView(
            buildTileButton(
                iconRes = R.drawable.ic_float_open_app,
                title = "主界面",
                active = false,
                activeAccent = COLOR_AMBER,
                activeSub = null,
                marginEndPx = 0
            ) { onOpenMainAppClick() }
        )
        card.addView(row2)

        val cardParams = FrameLayout.LayoutParams(
            cardWidth,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply {
            topMargin = dp(42f)
        }
        scrim.addView(card, cardParams)

        // Position cleanly right below the actual status bar inset
        scrim.setOnApplyWindowInsetsListener { _, insets ->
            val topInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
                ).top
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop
            }
            val lp = card.layoutParams as FrameLayout.LayoutParams
            val desiredTop = topInset + dp(10f)
            if (lp.topMargin != desiredTop) {
                lp.topMargin = desiredTop
                card.layoutParams = lp
            }
            insets
        }

        // Smooth Control-Center style slide-down & fade-in
        scrim.animate()
            .alpha(1f)
            .setDuration(130L)
            .start()
        card.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(160L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        return scrim
    }

    private fun buildTileButton(
        iconRes: Int,
        title: String,
        active: Boolean,
        activeAccent: Int,
        activeSub: String?,
        marginEndPx: Int,
        onClick: () -> Unit
    ): View {
        val bgColor = if (active) withAlpha(activeAccent, 0x26) else COLOR_TILE_BG
        val strokeColor = if (active) withAlpha(activeAccent, 0x99) else COLOR_TILE_STROKE

        val tileBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16f).toFloat()
            setColor(bgColor)
            setStroke(dp(1f).coerceAtLeast(1), strokeColor)
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16f).toFloat()
            setColor(Color.WHITE)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = RippleDrawable(ColorStateList.valueOf(0x2EFFFFFF), tileBg, mask)
            setPadding(dp(14f), dp(14f), dp(12f), dp(14f))
            layoutParams = LinearLayout.LayoutParams(0, dp(64f), 1f).apply {
                marginEnd = marginEndPx
            }
            setOnClickListener {
                if (!actionTaken) {
                    actionTaken = true
                    onClick()
                }
            }
        }

        val iconView = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(if (active) activeAccent else COLOR_TEXT)
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f)).apply {
                marginEnd = dp(10f)
            }
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val titleView = TextView(this).apply {
            text = title
            setTextColor(if (active) activeAccent else COLOR_TEXT)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        textCol.addView(titleView)

        if (active && activeSub != null) {
            val subView = TextView(this).apply {
                text = activeSub
                setTextColor(withAlpha(activeAccent, 0xCC))
                textSize = 11f
                maxLines = 1
            }
            textCol.addView(subView)
        }

        container.addView(iconView)
        container.addView(textCol)
        return container
    }

    // -------------------------------------------------------------- actions

    private fun onAutoCaptureClick() {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager

        if (AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService) {
            AutoCaptureService.requestStop(this)
            QuickSettingsTiles.requestSync(this)
            finishSilently()
            return
        }

        if (!hasCameraPermission()) {
            showToast("需相机权限")
            openMainAppWithUnlockIfNeeded()
            return
        }

        val state = sessionManager.state.value
        if (CameraRecordingService.isRunning ||
            sessionManager.isBoundToRecordingService ||
            state.isRecording ||
            state.isStartingRecording
        ) {
            showToast("录像中")
            finishSilently()
            return
        }

        if (FloatingCameraService.isRunning || sessionManager.isBoundToOverlay) {
            sessionManager.unbindOverlay(triggerHandback = false)
            FloatingCameraService.requestStop(this)
        }

        hideCardImmediately()
        AutoCaptureService.start(this)
        finishOnceServiceForegrounded { AutoCaptureService.isRunning }
    }

    private fun onBackgroundRecordingClick() {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager
        val state = sessionManager.state.value

        if (CameraRecordingService.isRunning || sessionManager.isBoundToRecordingService) {
            CameraRecordingService.requestStop(this)
            QuickSettingsTiles.requestSync(this)
            finishSilently()
            return
        }

        if (sessionManager.isBoundToOverlay && (state.isRecording || state.isStartingRecording)) {
            sessionManager.stopRecording()
            QuickSettingsTiles.requestSync(this)
            finishSilently()
            return
        }

        if (!hasCameraPermission()) {
            showToast("需相机权限")
            openMainAppWithUnlockIfNeeded()
            return
        }

        if (AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService) {
            sessionManager.unbindAutoCapture(triggerHandback = false)
            AutoCaptureService.requestStop(this)
        }
        if (FloatingCameraService.isRunning || sessionManager.isBoundToOverlay) {
            sessionManager.unbindOverlay(triggerHandback = false)
            FloatingCameraService.requestStop(this)
        }

        hideCardImmediately()
        sessionManager.startBackgroundSafeRecording(hasAudioPermission = hasAudioPermission())
        finishOnceServiceForegrounded { CameraRecordingService.isRunning }
    }

    private fun onFloatingCameraClick() {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager

        if (FloatingCameraService.isRunning || sessionManager.isBoundToOverlay) {
            FloatingCameraService.requestStop(this)
            QuickSettingsTiles.requestSync(this)
            finishSilently()
            return
        }

        val startFloating = {
            if (!hasCameraPermission()) {
                showToast("需相机权限")
                openMainApp()
                finishSilently()
            } else if (!Settings.canDrawOverlays(this)) {
                showToast("需悬浮窗权限")
                openOverlayPermissionSettings()
                finishSilently()
            } else {
                val state = sessionManager.state.value
                if (CameraRecordingService.isRunning ||
                    sessionManager.isBoundToRecordingService ||
                    state.isRecording ||
                    state.isStartingRecording
                ) {
                    showToast("录像中")
                    finishSilently()
                } else {
                    if (AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService) {
                        sessionManager.unbindAutoCapture(triggerHandback = false)
                        AutoCaptureService.requestStop(this)
                    }
                    hideCardImmediately()
                    FloatingCameraService.start(this)
                    finishOnceServiceForegrounded { FloatingCameraService.isRunning }
                }
            }
        }

        // System overlays cannot render over a secure lock screen; unlock smoothly first.
        runAfterUnlockIfLocked(startFloating)
    }

    private fun onOpenMainAppClick() {
        openMainAppWithUnlockIfNeeded()
    }

    // -------------------------------------------------------------- helpers

    private fun openMainAppWithUnlockIfNeeded() {
        runAfterUnlockIfLocked {
            openMainApp()
            finishSilently()
        }
    }

    private fun runAfterUnlockIfLocked(block: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            hideCardImmediately()
            km.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        block()
                    }

                    override fun onDismissCancelled() {
                        finishSilently()
                    }

                    override fun onDismissError() {
                        finishSilently()
                    }
                }
            )
        } else {
            block()
        }
    }

    private fun hideCardImmediately() {
        rootScrim?.visibility = View.INVISIBLE
    }

    private fun finishOnceServiceForegrounded(isStarted: () -> Boolean) {
        val deadlineMs = SystemClock.elapsedRealtime() + FGS_HANDSHAKE_TIMEOUT_MS
        val poll = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                if (isStarted() || SystemClock.elapsedRealtime() >= deadlineMs) {
                    QuickSettingsTiles.requestSync(this@TileMenuActivity)
                    finishSilently()
                } else {
                    handler.postDelayed(this, FGS_POLL_INTERVAL_MS)
                }
            }
        }
        pendingFinishRunnable = poll
        handler.postDelayed(poll, FGS_POLL_INTERVAL_MS)
    }

    private fun clearPendingFinish() {
        pendingFinishRunnable?.let { handler.removeCallbacks(it) }
        pendingFinishRunnable = null
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun openMainApp() {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        runCatching { startActivity(launchIntent) }
    }

    private fun openOverlayPermissionSettings() {
        val settingsIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = Uri.fromParts("package", packageName, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { startActivity(settingsIntent) }
            .onFailure { openMainApp() }
    }

    private fun showToast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    private fun finishSilently() {
        clearPendingFinish()
        if (!isFinishing) {
            finish()
        }
        disableCloseTransition()
    }

    @Suppress("DEPRECATION")
    private fun disableOpenTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    @Suppress("DEPRECATION")
    private fun disableCloseTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    companion object {
        private const val FGS_POLL_INTERVAL_MS = 25L
        private const val FGS_HANDSHAKE_TIMEOUT_MS = 600L

        private const val COLOR_SCRIM = 0x5C000000
        private const val COLOR_CARD_BG = 0xF5121216.toInt()
        private const val COLOR_CARD_STROKE = 0x26FFFFFF
        private const val COLOR_TILE_BG = 0xFF1C1C23.toInt()
        private const val COLOR_TILE_STROKE = 0x1AFFFFFF
        private const val COLOR_TEXT = 0xFFF4F4F5.toInt()
        private const val COLOR_TEXT_DIM = 0x99FFFFFF.toInt()
        private const val COLOR_AMBER = 0xFFF59E0B.toInt()
        private const val COLOR_CRIMSON = 0xFFEF4444.toInt()
    }
}
