# --- youtubedl-android & FFmpeg ---
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.youtubedl_common.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-dontwarn com.yausername.**

# Jackson (usado internamente por youtubedl-android para deserializar VideoInfo y formatos)
-keepattributes *Annotation*,EnclosingMethod,Signature
-keep class com.fasterxml.jackson.** { *; }
-keepclassmembers class * {
    @com.fasterxml.jackson.annotation.* *;
}
-dontwarn com.fasterxml.jackson.**

# Apache Commons / ZIP usados por el extractor de binarios
-dontwarn org.apache.commons.**

# --- kotlinx.serialization ---
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.ytdlpdownloader.**$$serializer { *; }
-keepclassmembers class com.example.ytdlpdownloader.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.ytdlpdownloader.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# --- Coroutines ---
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
