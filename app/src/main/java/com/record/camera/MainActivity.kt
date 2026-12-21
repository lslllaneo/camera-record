package com.record.camera

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.record.camera.camera.AutoCaptureService
import com.record.camera.camera.FloatingCameraService
import com.record.camera.ui.camera.CameraScreen
import com.record.camera.ui.gallery.GalleryFilter
import com.record.camera.ui.gallery.GalleryScreen
import com.record.camera.ui.theme.VelumTheme
import com.record.camera.ui.viewer.ViewerScreen
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.lang.ref.WeakReference

class MainActivity : ComponentActivity() {

    private val _volumeShutterEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val volumeShutterEvents = _volumeShutterEvents.asSharedFlow()

    @Volatile
    private var isCameraRouteActive: Boolean = true

    override fun onResume() {
        super.onResume()
        // Returning to the full app UI always hands the camera back from the floating window.
        FloatingCameraService.requestStop(this)
        val app = application as VelumApplication
        if (AutoCaptureService.isRunning && app.appSettings.state.value.autoStopOnAppResume) {
            AutoCaptureService.requestStop(this)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isCameraRouteActive &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            val app = application as VelumApplication
            if (app.appSettings.state.value.volumeKeyShutter) {
                if (event?.repeatCount == 0) {
                    _volumeShutterEvents.tryEmit(Unit)
                }
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activityRef = WeakReference(this)

        enableEdgeToEdge()

        val app = application as VelumApplication
        val repository = app.repository
        val sessionManager = app.cameraSessionManager
        val audioManager = app.audioRecordingManager

        setContent {
            val appSettingsState by app.appSettings.state.collectAsStateWithLifecycle()
            val isDark = appSettingsState.themeMode.isDarkTheme(isSystemInDarkTheme())

            VelumTheme(darkTheme = isDark) {
                LaunchedEffect(Unit) {
                    repository.reconcileVault()
                }

                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route ?: "camera"

                LaunchedEffect(currentRoute) {
                    isCameraRouteActive = currentRoute == "camera"
                }

                val useDarkSystemBars = (currentRoute == "camera") ||
                    currentRoute.startsWith("viewer") ||
                    isDark
                LaunchedEffect(useDarkSystemBars) {
                    val barStyle = if (useDarkSystemBars) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(
                        statusBarStyle = barStyle,
                        navigationBarStyle = barStyle
                    )
                }

                NavHost(
                    navController = navController,
                    startDestination = "camera",
                    enterTransition = { fadeIn(tween(200)) },
                    exitTransition = { fadeOut(tween(180)) }
                ) {
                    composable("camera") {
                        CameraScreen(
                            repository = repository,
                            sessionManager = sessionManager,
                            audioManager = audioManager,
                            volumeShutterEvents = volumeShutterEvents,
                            onOpenGallery = {
                                navController.navigate("gallery")
                            }
                        )
                    }

                    composable(
                        route = "gallery",
                        enterTransition = {
                            slideInHorizontally(tween(260)) { it / 5 } + fadeIn(tween(220))
                        },
                        exitTransition = { fadeOut(tween(180)) },
                        popEnterTransition = { fadeIn(tween(200)) },
                        popExitTransition = {
                            slideOutHorizontally(tween(240)) { it / 5 } + fadeOut(tween(180))
                        }
                    ) {
                        GalleryScreen(
                            repository = repository,
                            onBack = { navController.popBackStack() },
                            onOpenViewer = { mediaId, filter ->
                                navController.navigate("viewer/$mediaId/${filter.name}")
                            }
                        )
                    }

                    composable(
                        route = "viewer/{mediaId}/{filter}",
                        arguments = listOf(
                            navArgument("mediaId") { type = NavType.LongType },
                            navArgument("filter") { type = NavType.StringType }
                        ),
                        enterTransition = {
                            scaleIn(initialScale = 0.94f, animationSpec = tween(220)) + fadeIn(tween(200))
                        },
                        exitTransition = { fadeOut(tween(160)) },
                        popEnterTransition = { fadeIn(tween(180)) },
                        popExitTransition = {
                            scaleOut(targetScale = 0.94f, animationSpec = tween(200)) + fadeOut(tween(180))
                        }
                    ) { backStackEntry ->
                        val mediaId = backStackEntry.arguments?.getLong("mediaId") ?: -1L
                        val filterName = backStackEntry.arguments?.getString("filter")
                        val filter = runCatching {
                            GalleryFilter.valueOf(filterName ?: GalleryFilter.ALL.name)
                        }.getOrDefault(GalleryFilter.ALL)

                        ViewerScreen(
                            repository = repository,
                            initialMediaId = mediaId,
                            activeFilter = filter,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (activityRef?.get() === this) activityRef = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var activityRef: WeakReference<MainActivity>? = null

        /** Finishes and removes the app task when exiting via the floating-window shortcut. */
        fun finishTaskIfAlive() {
            activityRef?.get()?.finishAndRemoveTask()
        }
    }
}
