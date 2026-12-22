# Orbit release rules. R8 shrinks and obfuscates; libraries ship their own consumer rules.
-dontwarn com.google.mlkit.**
-keep class com.orbit.social.BuildConfig { *; }
