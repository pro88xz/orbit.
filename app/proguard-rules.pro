# Orbit release rules. R8 shrinks and obfuscates; libraries ship their own consumer rules.
-dontwarn com.google.mlkit.**
-keep class com.orbit.social.BuildConfig { *; }
-keep class io.livekit.** { *; }
-keep class org.webrtc.** { *; }
-keep class livekit.org.webrtc.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn io.livekit.**
-dontwarn org.webrtc.**
-dontwarn livekit.org.webrtc.**
# Credential Manager finds its Play services provider by name.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
