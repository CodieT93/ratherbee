# Keep MapLibre and AndroidX reflection targets intact
-keep class org.maplibre.** { *; }
-dontwarn org.maplibre.**
-keep class com.google.gson.** { *; }
-dontwarn com.google.gson.**
