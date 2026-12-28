# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# youtubedl-android (none of the 0.18.1 AARs ship consumer proguard.txt)
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.youtubedl_common.** { *; }
-keep class com.yausername.ffmpeg.** { *; }

# Apache Commons Compress: ExtraFieldUtils.<clinit>() instantiates ZipExtraField subclasses via Class.newInstance().
# Scoped to archivers.zip to avoid keeping XZ/LZMA classes that reference optional missing org.tukaani.xz.*.
-keep class org.apache.commons.compress.archivers.zip.** { *; }
