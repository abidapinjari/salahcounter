# Wear OS lean release R8 rules

# Strip verbose/debug/info logs in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Keep kotlinx.serialization serializers used in :shared:core-data
-keepattributes *Annotation*, InnerClasses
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

# Keep Wear OngoingActivity, TileService, and Service classes referenced from manifest
-keep class com.namazcounter.wear.WearMainActivity { *; }
-keep class com.namazcounter.wear.service.WearPrayerSensorService { *; }
-keep class com.namazcounter.wear.tile.WearQuickLaunchTileService { *; }
-keep class com.namazcounter.wear.sync.WearCommandListenerService { *; }
