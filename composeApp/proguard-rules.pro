# Preserve attributes required for MediaPipe, Protobuf, and AutoValue reflection under R8 full mode
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

# MediaPipe Tasks Vision & JNI runtime
-keep class com.google.mediapipe.** { *; }
-keep interface com.google.mediapipe.** { *; }
-keep enum com.google.mediapipe.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-dontwarn com.google.mediapipe.**
-dontwarn com.google.auto.value.**

# Protobuf-Lite runtime & generated messages (accessed via Unsafe / reflection)
-keep class com.google.protobuf.** { *; }
-keep interface com.google.protobuf.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite$Builder { *; }
-keep class * implements com.google.protobuf.Internal$EnumLite { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    *** newBuilder();
    *** parseFrom(...);
    *** getDefaultInstance();
    *** parser();
}

# Flogger (used internally by MediaPipe; resolves Platform backend via Class.forName reflection)
-keep class com.google.common.flogger.backend.PlatformProvider { *; }
-keep class * extends com.google.common.flogger.backend.Platform { *; }
-keep class com.google.common.flogger.backend.system.** { *; }
-keep class com.google.common.flogger.backend.android.** { *; }
-dontwarn com.google.common.flogger.**

# CameraX uses reflection for camera provider & config initialization
-keep class androidx.camera.** { *; }
-keep interface androidx.camera.** { *; }

# Strip debug-only logging calls in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Keep kotlinx.serialization serializers used in :shared:core-data and Wear Data Layer sync
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.namazcounter.domain.**$$serializer { *; }
-keepclassmembers class com.namazcounter.domain.** {
    *** Companion;
}
-keepclasseswithmembers class com.namazcounter.domain.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep manifest-declared Wear Data Layer listener service on Phone
-keep class com.namazcounter.platform.PhoneWearableListenerService { *; }
