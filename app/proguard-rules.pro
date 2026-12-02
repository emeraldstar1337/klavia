# Klavia ProGuard / R8 rules
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}
