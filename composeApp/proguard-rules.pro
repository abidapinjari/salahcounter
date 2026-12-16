# ==============================================================================
# Namaz Counter — Release R8 / ProGuard Configuration
# ==============================================================================

# Preserve attributes required for MediaPipe, Protobuf, Kotlin metadata, and readable
# crash/profiler traces (exact source filenames & line numbers for core detection).
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*, SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
-repackageclasses 'o'

# ------------------------------------------------------------------------------
# 1. Core Detection & Prayer Recognition Engine (Unobfuscated + Optimal Speed)
# ------------------------------------------------------------------------------
# Uses -keepnames,allowoptimization (NOT -keep) so that:
#  - Core detection & state-machine class/member names remain UNOBFUSCATED in
#    release DEX, profilers, and crash reports.
#  - R8 full-mode optimizer is STILL free to inline hot-loop math helpers
#    (e.g. Vec3/angleDeg), devirtualize calls, and shrink dead code for peak
#    14 fps vision & 25-50 Hz IMU throughput.
-keepnames,allowoptimization class com.namazcounter.domain.PostureClassifier
-keepnames,allowoptimization class com.namazcounter.domain.PostureStabilizer
-keepnames,allowoptimization class com.namazcounter.domain.PersonFittingDetector
-keepnames,allowoptimization class com.namazcounter.domain.WorshipperTracker
-keepnames,allowoptimization class com.namazcounter.domain.NormalizedBounds
-keepnames,allowoptimization class com.namazcounter.domain.DetectedPerson
-keepnames,allowoptimization class com.namazcounter.domain.MultiPersonTrackState
-keepnames,allowoptimization class com.namazcounter.domain.SensorFusionPostureClassifier
-keepnames,allowoptimization class com.namazcounter.domain.PocketEnclosureDetector
-keepnames,allowoptimization class com.namazcounter.domain.CameraContextGuard
-keepnames,allowoptimization class com.namazcounter.domain.WindowedMotionFeatures
-keepnames,allowoptimization class com.namazcounter.domain.CalibratedAngularClassifier
-keepnames,allowoptimization class com.namazcounter.domain.CalibrationSession
-keepnames,allowoptimization class com.namazcounter.domain.SensorGapDetector
-keepnames,allowoptimization class com.namazcounter.domain.WatchPrayerRecognitionEngine
-keepnames,allowoptimization class com.namazcounter.domain.DefaultPrayerRecognitionEngine
-keepnames,allowoptimization class com.namazcounter.domain.PrayerRecognitionEngine
-keepnames,allowoptimization class com.namazcounter.domain.RakatCounter
-keepnames,allowoptimization class com.namazcounter.domain.RakatCounter$**
-keepnames,allowoptimization class com.namazcounter.domain.PrayerSession
-keepnames,allowoptimization class com.namazcounter.domain.DetectionModelsKt
-keepnames,allowoptimization class com.namazcounter.domain.DetectionV2ContractsKt

# Preserve unobfuscated member names on core detection & engine types while allowing inlining
-keepclassmembernames,allowoptimization class com.namazcounter.domain.PostureClassifier { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.PostureStabilizer { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.PersonFittingDetector { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.SensorFusionPostureClassifier { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.PocketEnclosureDetector { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.CameraContextGuard { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.WindowedMotionFeatures { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.CalibratedAngularClassifier { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.CalibrationSession { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.SensorGapDetector { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.WatchPrayerRecognitionEngine { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.DefaultPrayerRecognitionEngine { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.PrayerRecognitionEngine { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.RakatCounter { *; }
-keepclassmembernames,allowoptimization class com.namazcounter.domain.PrayerSession { *; }

# Keep core detection value/model/enum class names unobfuscated while allowing optimization
-keepnames,allowoptimization class com.namazcounter.domain.Landmark
-keepnames,allowoptimization class com.namazcounter.domain.PoseFrame
-keepnames,allowoptimization class com.namazcounter.domain.PoseIndex
-keepnames,allowoptimization enum com.namazcounter.domain.Posture
-keepnames,allowoptimization enum com.namazcounter.domain.PostureLabel
-keepnames,allowoptimization enum com.namazcounter.domain.TrackingMode
-keepnames,allowoptimization enum com.namazcounter.domain.CaptureSource
-keepnames,allowoptimization enum com.namazcounter.domain.WristSide
-keepnames,allowoptimization enum com.namazcounter.domain.CrownOrientation
-keepnames,allowoptimization enum com.namazcounter.domain.PrayerHandStyle
-keepnames,allowoptimization enum com.namazcounter.domain.Phase
-keepnames,allowoptimization enum com.namazcounter.domain.MatchStatus
-keepnames,allowoptimization enum com.namazcounter.domain.CounterConfidence
-keepnames,allowoptimization enum com.namazcounter.domain.CameraGuardReason
-keepnames,allowoptimization enum com.namazcounter.domain.SensorAvailabilityState
-keepnames,allowoptimization class com.namazcounter.domain.Vec3
-keepnames,allowoptimization class com.namazcounter.domain.WatchPostureAnchors
-keepnames,allowoptimization class com.namazcounter.domain.MotionFeatureView
-keepnames,allowoptimization class com.namazcounter.domain.SensorSnapshot
-keepnames,allowoptimization class com.namazcounter.domain.SensorCapabilities
-keepnames,allowoptimization class com.namazcounter.domain.SensorEngineStatus
-keepnames,allowoptimization class com.namazcounter.domain.SensorGapStatus
-keepnames,allowoptimization class com.namazcounter.domain.PocketDetectionResult
-keepnames,allowoptimization class com.namazcounter.domain.CameraGuardState
-keepnames,allowoptimization class com.namazcounter.domain.MissedSujoodWarning
-keepnames,allowoptimization class com.namazcounter.domain.CounterState
-keepnames,allowoptimization class com.namazcounter.domain.SessionState
-keepnames,allowoptimization class com.namazcounter.domain.SessionEvent
-keepnames,allowoptimization class com.namazcounter.domain.SessionEvent$**
-keepnames,allowoptimization class com.namazcounter.domain.RecognitionSnapshot
-keepnames,allowoptimization class com.namazcounter.domain.EngineStepResult
-keepnames,allowoptimization class com.namazcounter.domain.PrayerSessionResult
-keepnames,allowoptimization class com.namazcounter.domain.fusion.**

# Eliminate compiler-inserted Kotlin parameter/expression null-check overhead in release hot loops
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
}

# ------------------------------------------------------------------------------
# 2. MediaPipe Tasks Vision (PoseLandmarker only), JNI, Protobuf-Lite & Flogger
# ------------------------------------------------------------------------------
# Keep ONLY the exact JNI FindClass targets, native methods, callback interfaces, and
# reflection-looked-up logging enums so R8 strips ~300+ unused MediaPipe task/proto/GPU classes
# while keeping PoseLandmarker CPU inference 100% intact.
-keep class com.google.mediapipe.framework.MediaPipeException { *; }
-keep class com.google.mediapipe.framework.Packet { *; }
-keep class com.google.mediapipe.framework.PacketCreator { *; }
-keep class com.google.mediapipe.framework.PacketGetter { *; }
-keep class com.google.mediapipe.framework.AndroidPacketCreator { *; }
-keep class com.google.mediapipe.framework.AndroidPacketGetter { *; }
-keep class com.google.mediapipe.framework.AndroidAssetUtil { *; }
-keep class com.google.mediapipe.framework.Graph { *; }
-keep class com.google.mediapipe.framework.PacketCallback { *; }
-keep class com.google.mediapipe.framework.PacketListCallback { *; }
-keep class com.google.mediapipe.framework.PacketWithHeaderCallback { *; }
-keep class com.google.mediapipe.framework.NativePacketCallback { *; }
-keep class com.google.mediapipe.framework.ProtoUtil { *; }
-keep class com.google.mediapipe.framework.ProtoUtil$SerializedMessage { *; }
-keep class com.google.mediapipe.framework.TextureReleaseCallback { *; }
-keep class com.google.mediapipe.framework.TypeNameRegistry* { *; }
-keep class com.google.mediapipe.tasks.core.OutputHandler* { *; }
-keep class com.google.mediapipe.tasks.core.ErrorListener { *; }
-keep enum com.google.mediapipe.proto.MediaPipeLoggingEnumsProto$* {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-dontwarn com.google.mediapipe.**
-dontwarn com.google.auto.value.**

# Protobuf-Lite: preserve Unsafe-accessed fields and reflective factory methods ONLY on
# reachable GeneratedMessageLite subclasses so unused proto schemas are stripped by R8.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
    *** newBuilder();
    *** parseFrom(...);
    *** getDefaultInstance();
    *** parser();
    protected java.lang.Object dynamicMethod(...);
}
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite$Builder {
    <methods>;
}
-keepclassmembers class * implements com.google.protobuf.Internal$EnumLite {
    public static *** forNumber(int);
}

# Flogger (used internally by MediaPipe; resolves Platform backend via Class.forName reflection)
-keep class com.google.common.flogger.backend.PlatformProvider { *; }
-keep class * extends com.google.common.flogger.backend.Platform { *; }
-keep class com.google.common.flogger.backend.system.** { *; }
-keep class com.google.common.flogger.backend.android.** { *; }
-dontwarn com.google.common.flogger.**

# CameraX ships official consumer ProGuard rules for Camera2Config$DefaultProvider & Quirk
# subclasses; keep CameraXConfig$Provider implementations and let R8 shrink unused camera modules.
-keep class * implements androidx.camera.core.CameraXConfig$Provider { *; }

# ------------------------------------------------------------------------------
# 3. Strip Debug Logging in Release Builds
# ------------------------------------------------------------------------------
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# ------------------------------------------------------------------------------
# 4. kotlinx.serialization & Manifest-Declared Platform Services
# ------------------------------------------------------------------------------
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

# Keep manifest-declared services on Phone
-keep class com.namazcounter.platform.PrayerSensorForegroundService { *; }
-keep class com.namazcounter.platform.PhoneWearableListenerService { *; }
