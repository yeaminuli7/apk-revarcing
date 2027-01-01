# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# ML Kit on-device translation. Needed only if minify is turned on later.
-keep class com.google.mlkit.nl.translate.** { *; }
-keep class com.google.mlkit.** { *; }

# ---------------------------------------------------------------------------
# R8 (minify) rules — enabled in release builds from BalaSpeak 2.0
# ---------------------------------------------------------------------------

# Keep line numbers so crash traces stay readable
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room: entities are reflectively mapped; keep their columns intact
-keep @androidx.room.Entity class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
# Room-generated database/DAO implementations are also located by their
# <Database>_Impl / <Dao>_Impl class names — never rename or strip them.
-keep class **_Impl { *; }

# Moshi + Retrofit (converter-moshi resolves adapters reflectively)
-keepnames @com.squareup.moshi.JsonClass class *
-keepclassmembers class * { @com.squareup.moshi.Json <fields>; }
-keep class * extends com.squareup.moshi.JsonAdapter { <init>(...); }
-keep class **JsonAdapter { *; }
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Coroutines debug metadata is safe to drop
-dontwarn kotlinx.coroutines.debug.**

# Release build: strip logging calls entirely — no debug output ships to users.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}
