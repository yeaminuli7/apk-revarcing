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

# ---------------------------------------------------------------------------
# ML Kit — R8 MUST NOT touch any of this.
#
# ML Kit resolves its own dependency graph by CLASS OBJECT (Firebase Components),
# and the class names are baked into generated component descriptors. With R8
# repackaging/renaming them the lookup fails, which used to crash the app before
# the activity was even created:
#
#   Unable to get provider com.google.mlkit.common.internal.MlKitInitProvider:
#   Unsatisfied dependency for component Component<[class ...zzae]>{...}: class bj1
#
# So keep every ML Kit / GMS-MLKit / Firebase-Components class, interface and
# package name (no renaming, no repackaging, no removal).
# ---------------------------------------------------------------------------
-keep class com.google.mlkit.** { *; }
-keep interface com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep interface com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.firebase.components.** { *; }
-keep interface com.google.firebase.components.** { *; }
-keep class com.google.firebase.** { *; }
-keeppackagenames com.google.mlkit.**,com.google.android.gms.internal.mlkit_**,com.google.firebase.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.google.mlkit.**
-dontwarn com.google.firebase.**

# ---------------------------------------------------------------------------
# R8 (minify) rules — enabled in release builds from BalaSpeak 2.0
# ---------------------------------------------------------------------------

# Keep line numbers so crash traces stay readable
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room: entities are reflectively mapped; keep their columns intact
-keep @androidx.room.Entity class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Moshi + Retrofit (converter-moshi resolves adapters reflectively)
-keepnames @com.squareup.moshi.JsonClass class *
-keepclassmembers class * { @com.squareup.moshi.Json <fields>; }
-keep class * extends com.squareup.moshi.JsonAdapter { <init>(...); }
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

# The tinyasr JNI bridge: the native side resolves these by their full JVM name
# (Java_com_example_asr_TinyAsrNative_*), so neither the class nor its native
# method names may be renamed or stripped.
-keep class com.example.asr.TinyAsrNative { *; }
-keepclasseswithmembernames class com.example.asr.TinyAsrNative { native <methods>; }

# Same for the tinytranslate bridge (Java_com_example_translate_TinyTranslateNative_*).
-keep class com.example.translate.TinyTranslateNative { *; }
-keepclasseswithmembernames class com.example.translate.TinyTranslateNative { native <methods>; }
