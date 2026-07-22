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

# ── DJI SDK — garder toutes les classes (chargement dynamique via Helper) ──
-keep class dji.** { *; }
-keep class com.dji.** { *; }
-keep class com.secneo.** { *; }
-keepclassmembers class dji.** { *; }
-keepclassmembers class com.dji.** { *; }
-keepclassmembers class com.secneo.** { *; }
-dontwarn dji.**
-dontwarn com.dji.**
-dontwarn com.secneo.**

# ── Classes du projet référencées par réflexion ──────────────────────────────
-keep class com.pfa.droneplanner.** { *; }

# ── Mapbox (exclu du build mais mentionné dans le SDK DJI) ───────────────────
-dontwarn com.mapbox.**

# ── Général ──────────────────────────────────────────────────────────────────
-ignorewarnings

# Désactive la vérification du bytecode pour les classes DJI
-optimizations !code/allocation/variable