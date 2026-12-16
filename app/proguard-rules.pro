# Media3 / ExoPlayer
-dontwarn androidx.media3.**
-keep class androidx.media3.transformer.** { *; }
-keep class androidx.media3.muxer.** { *; }
-keep class androidx.media3.common.** { *; }

# Room
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers @androidx.room.Entity class * { *; }

# WorkManager
-keep class androidx.work.** { *; }
-dontwarn androidx.work.**
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# FFmpegKit JNI
-keep class com.arthenica.ffmpegkit.** { *; }
-dontwarn com.arthenica.ffmpegkit.**

# Adblock FFI
-keep class org.mlm.adblock.** { *; }
-dontwarn org.mlm.adblock.**

# BraveO media models & download entities
-keep class io.braveo.media.model.** { *; }
-keep class io.braveo.media.download.db.** { *; }

# WebView @JavascriptInterface bridges
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
