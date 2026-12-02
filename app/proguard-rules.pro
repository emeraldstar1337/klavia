# Klavia ProGuard / R8 rules
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}

# Preserve enum names used for DataStore persistence (valueOf / .name)
-keep enum dev.klavia.core.model.** { *; }
