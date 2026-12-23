# --- PocketStack release rules -------------------------------------------------
# R8 shrinks and obfuscates everything by default; these keep only what is reached
# by reflection, the manifest, or a framework callback.

# Activities, services and providers are instantiated by name from the manifest.
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.app.Application

# Custom views are inflated by class name from XML layouts.
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# RecyclerView adapters are bound reflectively by the framework.
-keep class * extends androidx.recyclerview.widget.RecyclerView$ViewHolder { *; }
-keepclassmembers class * extends androidx.recyclerview.widget.RecyclerView$Adapter { public *; }

# apksig is used on-device and touches a lot of java.security by reflection.
-keep class com.android.apksig.** { *; }
-dontwarn com.android.apksig.**
-keep class com.android.apksig.apk.ApkUtils { *; }
-keep class com.android.apksig.internal.** { *; }

# Keep the data model fields: they are written to / read from project.json by name.
-keepclassmembers class com.pocketstack.ide.project.Project { <fields>; }

# Keep enums used with values()/valueOf.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Entry points that the manifest or a lambda factory reaches indirectly.
-keep class com.pocketstack.ide.PocketStackApp { *; }

# Strip logging in release builds.
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
}

# Obfuscation: flatten package names, allow private-member access rewriting.
-repackageclasses 'ps'
-allowaccessmodification
-optimizationpasses 5

# --- aggressive shrinking/obfuscation for a closed-source build -----------------
-allowaccessmodification
-repackageclasses 'ps'
-overloadaggressively
-dontpreverify

# Nothing in the app is meant to be debugged from a stack trace.
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*
