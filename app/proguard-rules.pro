# Orbit release rules. R8 shrinks and obfuscates; libraries ship their own consumer rules.
-dontwarn com.google.mlkit.**
-keep class com.orbit.social.BuildConfig { *; }
-keep class io.livekit.** { *; }
-keep class org.webrtc.** { *; }
-dontwarn io.livekit.**
-dontwarn org.webrtc.**
# Credential Manager finds its Play services provider by name.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
