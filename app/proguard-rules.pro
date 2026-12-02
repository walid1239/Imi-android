# Preserve runtime metadata used by Firebase and Gson reflection.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class com.walid.chat.data.model.** { *; }

# Preserve WebRTC JNI classes and native callbacks in release builds.
-keep class org.webrtc.** { *; }
-keep class io.getstream.webrtc.android.** { *; }
-dontwarn org.webrtc.**
