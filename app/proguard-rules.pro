# Orbit release rules. R8 removes unused code, optimises the rest and shortens names.
#
# Only keep what something finds by name at run time. Most libraries ship their own rules and those apply by
# themselves: LiveKit's cover its WebRTC, protobuf and serializer classes. A blanket "keep" on a library
# switches shrinking off for all of it.

# Move every renamed class into one short package, which makes the dex smaller and says less about the code.
-repackageclasses

# Readable crash reports: real line numbers, no real file names. mapping.txt from the same build turns them back.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute Orbit

# No chatter in release. Warnings and errors stay.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# WebRTC's native code calls back into these by name. LiveKit keeps them too. Stated here because Live
# stops working without them.
-keep class livekit.org.webrtc.** { *; }
-keep class livekit.org.jni_zero.** { *; }

# Messages from the Live server fill these fields by name.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }

# ML Kit and Firebase create their parts by name. Their own rule keeps the classes, but R8 no longer counts the empty
# constructor as part of that. Without it the reader of other apps' marks can't start, and every video passes as original.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-dontwarn com.google.mlkit.**
# The camera looks. MediaPipe's native code calls back by name. Its logger looks for its caller on the stack by name as it
# starts, and when R8 folds that step into the caller nothing is found, no model starts and the looks do nothing.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.common.flogger.** { *; }
-dontwarn com.google.common.flogger.**
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
-dontwarn io.livekit.**
-dontwarn livekit.org.webrtc.**

# Credential Manager finds its Play services provider by name.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
