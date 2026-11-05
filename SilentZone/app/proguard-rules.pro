# Hush release shrinking rules.
#
# Room, Play Services, MapLibre, coroutines and Compose ship their own consumer rules, so nothing
# here keeps whole libraries (that only bloats the APK and hides real warnings).

# Room entities are read reflectively only through generated code, but keeping the model
# field names makes crash reports and database inspection readable.
-keep class com.silentzone.data.model.** { <fields>; }

# Strip verbose/debug logging from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
