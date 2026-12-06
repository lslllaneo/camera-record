package com.record.camera.camera

import android.annotation.SuppressLint
import android.app.Dialog
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.record.camera.MainActivity
import com.record.camera.R
import com.record.camera.ShortcutDispatchActivity
import com.record.camera.VelumApplication
import com.record.camera.util.Formatters

/**
 * Unified Quick Settings Tile ("Velum") for one-tap control from the pull-down shade
 * (both unlocked and directly on the lock screen).
 *
 * Tapping opens a compact picker with 4 actions:
 *  - 盲拍 (toggle background interval blind capture)
 *  - 后台录像 (toggle background video recording)
 *  - 悬浮窗 (toggle floating stealth camera)
 *  - 主界面 (open Velum main UI)
 *
 * Both starting and stopping automatically collapse the Quick Settings panel.
 */
class VelumControlTileService : TileService() {

    private val app: VelumApplication get() = application as VelumApplication
    private val sessionManager: CameraSessionManager get() = app.cameraSessionManager

    private var activeDialog: Dialog? = null

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onStopListening() {
        dismissDialogSafely()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        syncTile()
        val dialog = buildControlDialog()
        activeDialog = dialog
        runCatching { showDialog(dialog) }
            .onFailure {
                // Fallback if SystemUI refuses dialog attachment
                dispatchAction(
                    action = ShortcutDispatchActivity.ACTION_TOGGLE_AUTO_CAPTURE,
                    requestCode = REQ_AUTO_CAPTURE,
                    allowOnLockScreen = true,
                    isStopping = AutoCaptureService.isRunning
                )
            }
    }

    override fun onDestroy() {
        dismissDialogSafely()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- tile state

    private fun syncTile() {
        val tile = qsTile ?: return
        val state = sessionManager.state.value
        val recording = isRecordingActive(state)
        val autoCapturing = isAutoCaptureActive()
        val floating = isFloatingActive()

        tile.label = getString(R.string.tile_velum)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_velum)

        when {
            recording -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = if (state.isPaused) "录像暂停" else "录像中"
            }

            autoCapturing -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = when {
                    state.isAutoCapturePaused -> "盲拍暂停"
                    state.autoCapturedCount > 0 -> "盲拍 ${state.autoCapturedCount}张"
                    else -> "盲拍中"
                }
            }

            floating -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "悬浮窗"
            }

            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "待命"
            }
        }
        tile.updateTile()
    }

    private fun isRecordingActive(state: CameraSessionState): Boolean =
        CameraRecordingService.isRunning ||
            sessionManager.isBoundToRecordingService ||
            state.isRecording ||
            state.isStartingRecording

    private fun isAutoCaptureActive(): Boolean =
        AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService

    private fun isFloatingActive(): Boolean =
        FloatingCameraService.isRunning || sessionManager.isBoundToOverlay

    // -------------------------------------------------------------- picker dialog

    private fun buildControlDialog(): Dialog {
        val state = sessionManager.state.value
        val autoRunning = isAutoCaptureActive()
        val recRunning = isRecordingActive(state)
        val floatRunning = isFloatingActive()

        val dialog = Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(true)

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

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20f).toFloat()
                setColor(COLOR_CARD_BG)
                setStroke(dp(1f).coerceAtLeast(1), COLOR_CARD_STROKE)
            }
            setPadding(dp(16f), dp(14f), dp(16f), dp(10f))
        }

        // Compact header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(2f), dp(4f), dp(10f))
        }
        val titleView = TextView(this).apply {
            text = getString(R.string.tile_velum)
            setTextColor(COLOR_TEXT)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val badgeView = TextView(this).apply {
            text = statusSummary
            setTextColor(statusColor)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        header.addView(titleView)
        header.addView(badgeView)
        card.addView(header)
        card.addView(buildDivider())

        // 1. 盲拍
        card.addView(
            buildActionRow(
                iconRes = R.drawable.ic_tile_auto_capture,
                title = "盲拍",
                active = autoRunning,
                activeAccent = COLOR_AMBER,
                activeBadge = "停止"
            ) {
                dialog.dismiss()
                if (isLocked && autoRunning) {
                    AutoCaptureService.requestStop(this)
                    syncTile()
                    collapseOnLockScreenOnly()
                } else {
                    dispatchAction(
                        action = ShortcutDispatchActivity.ACTION_TOGGLE_AUTO_CAPTURE,
                        requestCode = REQ_AUTO_CAPTURE,
                        allowOnLockScreen = true,
                        isStopping = autoRunning
                    )
                }
            }
        )
        card.addView(buildDivider())

        // 2. 后台录像
        card.addView(
            buildActionRow(
                iconRes = R.drawable.ic_tile_recording,
                title = "后台录像",
                active = recRunning,
                activeAccent = COLOR_CRIMSON,
                activeBadge = "停止"
            ) {
                dialog.dismiss()
                if (isLocked && recRunning) {
                    if (CameraRecordingService.isRunning || sessionManager.isBoundToRecordingService) {
                        CameraRecordingService.requestStop(this)
                    } else {
                        sessionManager.stopRecording()
                    }
                    syncTile()
                    collapseOnLockScreenOnly()
                } else {
                    dispatchAction(
                        action = ShortcutDispatchActivity.ACTION_TOGGLE_BACKGROUND_RECORDING,
                        requestCode = REQ_RECORDING,
                        allowOnLockScreen = true,
                        isStopping = recRunning
                    )
                }
            }
        )
        card.addView(buildDivider())

        // 3. 悬浮窗
        card.addView(
            buildActionRow(
                iconRes = R.drawable.ic_tile_floating_camera,
                title = "悬浮窗",
                active = floatRunning,
                activeAccent = COLOR_AMBER,
                activeBadge = "关闭"
            ) {
                dialog.dismiss()
                if (isLocked && floatRunning) {
                    FloatingCameraService.requestStop(this)
                    syncTile()
                    collapseOnLockScreenOnly()
                } else {
                    // Overlay cannot render above secure keyguard, so opening prompts unlock cleanly.
                    dispatchAction(
                        action = ShortcutDispatchActivity.ACTION_TOGGLE_FLOATING_CAMERA,
                        requestCode = REQ_FLOATING,
                        allowOnLockScreen = false,
                        isStopping = floatRunning
                    )
                }
            }
        )
        card.addView(buildDivider())

        // 4. 主界面
        card.addView(
            buildActionRow(
                iconRes = R.drawable.ic_float_open_app,
                title = "主界面",
                active = false,
                activeAccent = COLOR_AMBER,
                activeBadge = null
            ) {
                dialog.dismiss()
                openMainAppAndCollapse()
            }
        )

        dialog.setContentView(
            card,
            ViewGroup.LayoutParams(dp(280f), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(280f), ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }
        return dialog
    }

    private fun buildActionRow(
        iconRes: Int,
        title: String,
        active: Boolean,
        activeAccent: Int,
        activeBadge: String?,
        onClick: () -> Unit
    ): View {
        val rowBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12f).toFloat()
            setColor(if (active) withAlpha(activeAccent, 0x22) else Color.TRANSPARENT)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = RippleDrawable(
                ColorStateList.valueOf(0x2AFFFFFF),
                rowBg,
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12f).toFloat()
                    setColor(Color.WHITE)
                }
            )
            setPadding(dp(10f), dp(12f), dp(10f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2f)
                bottomMargin = dp(2f)
            }
            setOnClickListener { onClick() }
        }

        val iconView = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(if (active) activeAccent else COLOR_TEXT)
            layoutParams = LinearLayout.LayoutParams(dp(20f), dp(20f)).apply {
                marginEnd = dp(12f)
            }
        }

        val labelView = TextView(this).apply {
            text = title
            setTextColor(if (active) activeAccent else COLOR_TEXT)
            textSize = 14.5f
            typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        row.addView(iconView)
        row.addView(labelView)

        if (active && activeBadge != null) {
            val pill = TextView(this).apply {
                text = activeBadge
                setTextColor(if (activeAccent == COLOR_AMBER) COLOR_OBSIDIAN else Color.WHITE)
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(10f), dp(3f), dp(10f), dp(3f))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10f).toFloat()
                    setColor(activeAccent)
                }
            }
            row.addView(pill)
        }

        return row
    }

    private fun buildDivider(): View = View(this).apply {
        setBackgroundColor(COLOR_DIVIDER)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(0.5f).coerceAtLeast(1)
        )
    }

    // -------------------------------------------------------- collapse & launch

    private fun dispatchAction(
        action: String,
        requestCode: Int,
        allowOnLockScreen: Boolean,
        isStopping: Boolean
    ) {
        val intent = Intent(this, ShortcutDispatchActivity::class.java).apply {
            this.action = action
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (isLocked && allowOnLockScreen) {
            // Start our showWhenLocked invisible Activity directly above the lock screen so the
            // user never gets prompted to unlock, while still collapsing the shade and satisfying
            // Android 14/15 foreground camera/microphone service requirements.
            val started = runCatching { startActivity(intent) }.isSuccess
            if (!started) {
                if (isStopping) {
                    // Already fallback-safe: stop directly without requiring unlock
                    stopByActionDirectly(action)
                } else {
                    collapseWithActivity(intent, requestCode)
                }
            }
            return
        }
        collapseWithActivity(intent, requestCode)
    }

    private fun collapseOnLockScreenOnly() {
        val intent = Intent(this, ShortcutDispatchActivity::class.java).apply {
            action = ShortcutDispatchActivity.ACTION_COLLAPSE_ONLY
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(intent) }
    }

    private fun openMainAppAndCollapse() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        collapseWithActivity(intent, REQ_MAIN)
    }

    private fun stopByActionDirectly(action: String) {
        when (action) {
            ShortcutDispatchActivity.ACTION_TOGGLE_AUTO_CAPTURE -> AutoCaptureService.requestStop(this)
            ShortcutDispatchActivity.ACTION_TOGGLE_BACKGROUND_RECORDING -> CameraRecordingService.requestStop(this)
            ShortcutDispatchActivity.ACTION_TOGGLE_FLOATING_CAMERA -> FloatingCameraService.requestStop(this)
        }
        syncTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun collapseWithActivity(intent: Intent, requestCode: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            runCatching { startActivityAndCollapse(pendingIntent) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { startActivityAndCollapse(intent) }
        }
    }

    private fun dismissDialogSafely() {
        runCatching { activeDialog?.dismiss() }
        activeDialog = null
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    companion object {
        private const val REQ_AUTO_CAPTURE = 4101
        private const val REQ_RECORDING = 4102
        private const val REQ_FLOATING = 4103
        private const val REQ_MAIN = 4104

        private const val COLOR_CARD_BG = 0xF5121216.toInt()
        private const val COLOR_CARD_STROKE = 0x26FFFFFF
        private const val COLOR_DIVIDER = 0x1AFFFFFF
        private const val COLOR_TEXT = 0xFFF4F4F5.toInt()
        private const val COLOR_TEXT_DIM = 0x99FFFFFF.toInt()
        private const val COLOR_AMBER = 0xFFF59E0B.toInt()
        private const val COLOR_CRIMSON = 0xFFEF4444.toInt()
        private const val COLOR_OBSIDIAN = 0xFF09090B.toInt()
    }
}
