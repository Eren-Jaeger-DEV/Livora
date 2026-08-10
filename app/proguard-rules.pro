-keep class dev.livora.** { *; }
-keepattributes *Annotation*
-keepclassmembers class * {
    @androidx.room.* *;
}
