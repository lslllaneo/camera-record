package com.record.camera

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

class MainActivity : ComponentActivity() {

    override fun onResume() {
        super.onResume()
        // Returning to the full app UI always hands the camera back from the floating window.
        FloatingCameraService.requestStop(this)
        val app = application as VelumApplication
        if (AutoCaptureService.isRunning && app.appSettings.state.value.autoStopOnAppResume) {
            AutoCaptureService.requestStop(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        val app = application as VelumApplication
        val repository = app.repository
        val sessionManager = app.cameraSessionManager

        setContent {
            val isDark = isSystemInDarkTheme()

            VelumTheme(darkTheme = isDark) {
                LaunchedEffect(Unit) {
                    repository.reconcileVault()
                }

                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route ?: "camera"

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
                    enterTransition = { fadeIn() },
                    exitTransition = { fadeOut() }
                ) {
                    composable("camera") {
                        CameraScreen(
                            repository = repository,
                            sessionManager = sessionManager,
                            onOpenGallery = {
                                navController.navigate("gallery")
                            }
                        )
                    }

                    composable(
                        route = "gallery",
                        enterTransition = { slideInHorizontally { it / 4 } + fadeIn() },
                        exitTransition = { fadeOut() },
                        popEnterTransition = { fadeIn() },
                        popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() }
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
                        )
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
}
