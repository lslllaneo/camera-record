package com.record.camera

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import com.record.camera.camera.AudioRecordingManager
import com.record.camera.camera.CameraSessionManager
import com.record.camera.data.AppSettings
import com.record.camera.data.MediaRepository
import com.record.camera.data.VelumDatabase

class VelumApplication : Application(), SingletonImageLoader.Factory {

    val appSettings: AppSettings by lazy { AppSettings(this) }
    val database: VelumDatabase by lazy { VelumDatabase.getInstance(this) }
    val repository: MediaRepository by lazy { MediaRepository(this, database.mediaDao()) }
    val cameraSessionManager: CameraSessionManager by lazy {
        CameraSessionManager(this, repository, appSettings)
    }
    val audioRecordingManager: AudioRecordingManager by lazy {
        AudioRecordingManager(this, repository, appSettings)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .build()
    }
}
