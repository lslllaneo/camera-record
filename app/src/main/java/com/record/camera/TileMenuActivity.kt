package com.record.camera

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.record.camera.camera.AutoCaptureService
import com.record.camera.camera.CameraRecordingService
import com.record.camera.camera.FloatingCameraService
import com.record.camera.camera.QuickSettingsTiles
import com.record.camera.data.ThemeMode
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.ui.theme.VelumTheme
import com.record.camera.ui.theme.VelumThemeTokens
import com.record.camera.util.Formatters

/**
 * Modern, thumb-ergonomic floating Control Center bottom sheet launched by the Quick Settings Tile.
 *
 * Uses Jetpack Compose + Material 3 + Android 12+ system backdrop blur while keeping
 * reliable Android 14/15 foreground-service & lockscreen execution guarantees.
 */
class TileMenuActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var pendingFinishRunnable: Runnable? = null
    private var actionTaken = false
    private val sheetVisibleState = mutableStateOf(false)
    private val scrimHiddenState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        disableOpenTransition()

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply {
                blurBehindRadius = 32
            }
        }

        val app = application as VelumApplication

        setContent {
            val appSettingsState by app.appSettings.state.collectAsStateWithLifecycle()
            val sessionState by app.cameraSessionManager.state.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (appSettingsState.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            LaunchedEffect(Unit) {
                sheetVisibleState.value = true
            }

            VelumTheme(darkTheme = isDark) {
                val visible by sheetVisibleState
                val hidden by scrimHiddenState

                if (!hidden) {
                    val sessionManager = app.cameraSessionManager
                    val autoRunning = AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService
                    val recRunning = CameraRecordingService.isRunning ||
                        sessionManager.isBoundToRecordingService ||
                        sessionState.isRecording ||
                        sessionState.isStartingRecording
                    val floatRunning = FloatingCameraService.isRunning || sessionManager.isBoundToOverlay

                    TileControlSheet(
                        visible = visible,
                        autoRunning = autoRunning,
                        autoPaused = sessionState.isAutoCapturePaused,
                        autoCount = sessionState.autoCapturedCount,
                        autoIntervalSec = appSettingsState.autoIntervalSec,
                        autoShotsPerRound = appSettingsState.autoShotsPerRound,
                        recRunning = recRunning,
                        recPaused = sessionState.isPaused,
                        recDurationMs = sessionState.recordingDurationMs,
                        floatRunning = floatRunning,
                        onDismiss = { dismissAnimated() },
                        onAutoCaptureClick = { runActionOnce { onAutoCaptureClick() } },
                        onBackgroundRecordingClick = { runActionOnce { onBackgroundRecordingClick() } },
                        onFloatingCameraClick = { runActionOnce { onFloatingCameraClick() } },
                        onOpenMainAppClick = { runActionOnce { onOpenMainAppClick() } },
                        onTogglePauseActive = {
                            when {
                                recRunning -> sessionManager.togglePauseRecording()
                                autoRunning -> AutoCaptureService.togglePause(this@TileMenuActivity)
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!actionTaken) {
            scrimHiddenState.value = false
            sheetVisibleState.value = true
        }
    }

    override fun onDestroy() {
        clearPendingFinish()
        super.onDestroy()
    }

    private fun runActionOnce(block: () -> Unit) {
        if (!actionTaken) {
            actionTaken = true
            block()
        }
    }

    private fun dismissAnimated() {
        if (actionTaken) return
        actionTaken = true
        sheetVisibleState.value = false
        handler.postDelayed({ finishSilently() }, 170L)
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
            showToast("录像进行中，请先停止录像")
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
                    showToast("录像进行中")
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
        scrimHiddenState.value = true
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

    companion object {
        private const val FGS_POLL_INTERVAL_MS = 25L
        private const val FGS_HANDSHAKE_TIMEOUT_MS = 600L
    }
}

@Composable
private fun TileControlSheet(
    visible: Boolean,
    autoRunning: Boolean,
    autoPaused: Boolean,
    autoCount: Int,
    autoIntervalSec: Int,
    autoShotsPerRound: Int,
    recRunning: Boolean,
    recPaused: Boolean,
    recDurationMs: Long,
    floatRunning: Boolean,
    onDismiss: () -> Unit,
    onAutoCaptureClick: () -> Unit,
    onBackgroundRecordingClick: () -> Unit,
    onFloatingCameraClick: () -> Unit,
    onOpenMainAppClick: () -> Unit,
    onTogglePauseActive: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    val anyActive = recRunning || autoRunning || floatRunning
    val statusAccent = when {
        recRunning -> extra.crimson
        autoRunning || floatRunning -> extra.accent
        else -> colors.onSurfaceVariant
    }
    val statusText = when {
        recRunning -> {
            val t = Formatters.formatDuration(recDurationMs)
            if (recPaused) "录像已暂停 $t" else "后台录像 $t"
        }

        autoRunning -> {
            val countPart = if (autoCount > 0) "已拍 ${autoCount} 张" else "盲拍中"
            if (autoPaused) "盲拍已暂停 · $countPart" else countPart
        }

        floatRunning -> "悬浮窗运行中"
        else -> "静默待命"
    }

    // Gentle breathing pulse for active recording / auto-capture status dot
    val infiniteTransition = rememberInfiniteTransition(label = "statusPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (extra.isDark) 0.46f else 0.32f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(VelumMotion.snappySpring()) { it / 3 } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(150)) { it / 3 } + fadeOut(tween(130))
        ) {
            Surface(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = 96.dp)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                shape = RoundedCornerShape(VelumRadius.Sheet),
                color = colors.surface.copy(alpha = if (extra.isDark) 0.96f else 0.98f),
                shadowElevation = 20.dp,
                border = BorderStroke(0.75.dp, extra.borderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    // Header: Brand + Live Status Pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = extra.accentSoft,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = null,
                                        tint = extra.accent,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Velum",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "快捷拍摄控制中心",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }

                        // Live Status Badge
                        Surface(
                            shape = RoundedCornerShape(VelumRadius.Pill),
                            color = when {
                                recRunning -> extra.crimsonSoft
                                autoRunning || floatRunning -> extra.accentSoft
                                else -> extra.cardElevated
                            },
                            border = BorderStroke(
                                0.75.dp,
                                if (anyActive) statusAccent.copy(alpha = 0.45f) else extra.borderSubtle
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (anyActive) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .alpha(if (recPaused || autoPaused) 0.5f else pulseAlpha)
                                            .clip(CircleShape)
                                            .background(statusAccent)
                                    )
                                }
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = statusAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Contextual Live Control Banner when Recording or Auto-Capturing
                    if (recRunning || autoRunning) {
                        Spacer(modifier = Modifier.height(14.dp))
                        val isPaused = if (recRunning) recPaused else autoPaused
                        val activeAccent = if (recRunning) extra.crimson else extra.accent
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (recRunning) extra.crimsonSoft else extra.accentSoft,
                            border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (recRunning) "后台录像控制" else "自动盲拍控制",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = activeAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        onClick = onTogglePauseActive,
                                        shape = RoundedCornerShape(VelumRadius.Pill),
                                        color = colors.surface
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                                contentDescription = null,
                                                tint = colors.onSurface,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = if (isPaused) "继续" else "暂停",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = colors.onSurface,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            if (recRunning) onBackgroundRecordingClick() else onAutoCaptureClick()
                                        },
                                        shape = RoundedCornerShape(VelumRadius.Pill),
                                        color = activeAccent
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Stop,
                                                contentDescription = null,
                                                tint = if (recRunning) Color.White else colors.onPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "结束",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (recRunning) Color.White else colors.onPrimary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Row 1: 自动盲拍 | 后台录像
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoActionTile(
                            icon = Icons.Rounded.Timelapse,
                            title = "自动盲拍",
                            subtitle = if (autoRunning) "运行中 · 点击停止" else "每 ${autoIntervalSec}s · ${autoShotsPerRound}张/轮",
                            active = autoRunning,
                            activeAccent = extra.accent,
                            activeSoftBg = extra.accentSoft,
                            onClick = onAutoCaptureClick,
                            modifier = Modifier.weight(1f)
                        )
                        BentoActionTile(
                            icon = Icons.Rounded.Videocam,
                            title = "后台录像",
                            subtitle = if (recRunning) "录制中 · 点击停止" else "锁屏与后台续录",
                            active = recRunning,
                            activeAccent = extra.crimson,
                            activeSoftBg = extra.crimsonSoft,
                            onClick = onBackgroundRecordingClick,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Row 2: 悬浮窗 | 主界面
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoActionTile(
                            icon = Icons.Rounded.PictureInPictureAlt,
                            title = "悬浮窗",
                            subtitle = if (floatRunning) "运行中 · 点击关闭" else "右侧贴边隐蔽小窗",
                            active = floatRunning,
                            activeAccent = extra.accent,
                            activeSoftBg = extra.accentSoft,
                            onClick = onFloatingCameraClick,
                            modifier = Modifier.weight(1f)
                        )
                        BentoActionTile(
                            icon = Icons.Rounded.CameraAlt,
                            title = "主界面",
                            subtitle = "完整相机与私有暗房",
                            active = false,
                            activeAccent = extra.accent,
                            activeSoftBg = extra.accentSoft,
                            onClick = onOpenMainAppClick,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun BentoActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    active: Boolean,
    activeAccent: Color,
    activeSoftBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    val containerBg by animateColorAsState(
        targetValue = if (active) activeSoftBg else extra.cardElevated,
        animationSpec = tween(180),
        label = "bentoBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) activeAccent.copy(alpha = 0.65f) else extra.borderSubtle,
        animationSpec = tween(180),
        label = "bentoBorder"
    )

    Surface(
        onClick = onClick,
        modifier = modifier.height(96.dp),
        shape = RoundedCornerShape(20.dp),
        color = containerBg,
        border = BorderStroke(if (active) 1.25.dp else 0.75.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = CircleShape,
                color = if (active) activeAccent else colors.surface,
                border = if (active) null else BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = if (active) {
                            if (activeAccent == extra.crimson) Color.White else colors.onPrimary
                        } else {
                            colors.onSurface
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (active) activeAccent else colors.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) activeAccent.copy(alpha = 0.85f) else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
