# SQLCipher's native code calls back into these classes by name.
-keep class net.zetetic.database.** { *; }
# ML Kit starts its parts by reflection. Without this, reading a bill photo fails in release builds only.
-keep class * implements com.google.firebase.components.ComponentRegistrar { void <init>(); }
