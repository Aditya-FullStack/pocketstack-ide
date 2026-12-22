# apksig reflects over nothing user-visible; keep it if minify is ever enabled.
-keep class com.android.apksig.** { *; }
-dontwarn com.android.apksig.**
