# SQLCipher loads these classes from native code.
-keep class net.zetetic.database.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# Enum names are stored in the database and in backups.
-keepclassmembers enum com.nitincreates.finora.** { *; }
# Strip verbose logging from release builds.
-assumenosideeffects class android.util.Log { public static int v(...); public static int d(...); public static int i(...); }
