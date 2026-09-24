# ==============================================================================
# SilentZone Production Proguard / R8 Configuration
# ==============================================================================

# 1. Room SQLite & Kotlin Models
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.silentzone.data.model.** { *; }
-keep class com.silentzone.data.db.** { *; }

# 2. OSMDroid Native Map
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# 3. Google Play Services Location & Geofencing
-keep class com.google.android.gms.location.** { *; }
-dontwarn com.google.android.gms.location.**

# 4. Kotlin Coroutines & Flow
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}

# 5. Jetpack Compose
-keep class androidx.compose.material.icons.** { *; }
-dontwarn androidx.compose.**

# 6. Keep Android Framework Callbacks & Components
-keepclassmembers class * extends android.app.Activity {
   public void *(android.view.View);
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
