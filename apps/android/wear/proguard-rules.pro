# Preserve generic signatures and annotations for Gson TypeToken deserialization under R8.
-keepattributes Signature
-keepattributes *Annotation*

# Keep Wear Data Layer JSON models and enum names intact.
-keep class io.asherman.enlight.wear.data.** { *; }
-keepclassmembers enum io.asherman.enlight.wear.data.** { *; }
