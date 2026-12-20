# Keep Room entities, DAOs & services under R8 minification
-keep class com.record.camera.data.** { *; }
-keep class com.record.camera.camera.CameraRecordingService { *; }
-keep class com.record.camera.camera.AudioRecordingService { *; }
-dontwarn com.google.errorprone.annotations.**
