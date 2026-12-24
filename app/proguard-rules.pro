-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepattributes SourceFile, LineNumberTable
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn retrofit2.**

-keepclassmembers class * {
    @com.squareup.moshi.Json *;
}
-keep class com.ska.phone.core.webrtc.network.** { *; }
-keep class com.ska.phone.core.webrtc.WebRtcMessageEntity { *; }
-keep class com.ska.phone.core.webrtc.CallNoteEntity { *; }
-keep class com.ska.phone.core.webrtc.VirtualContactEntity { *; }
-keep class com.ska.phone.core.webrtc.VirtualCallRecordEntity { *; }
-keep class com.ska.phone.core.webrtc.BlockedNumberEntity { *; }
-keep class com.ska.phone.core.webrtc.CallerFeedbackEntity { *; }
-keep class com.ska.phone.core.webrtc.ScheduledMessageEntity { *; }
-keep class com.ska.phone.core.webrtc.VoicemailEntity { *; }
-keep class com.ska.phone.core.webrtc.CallRecordingEntity { *; }
-keep class com.ska.phone.core.webrtc.ChatDisappearingSettingEntity { *; }
-keep class com.ska.phone.core.webrtc.CachedLinkPreviewEntity { *; }
-keep class com.ska.phone.core.webrtc.PhotoTimerMode { *; }

-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

-keep class kotlinx.serialization.** { *; }
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
-keep class com.example.PhoneFirebaseMessagingService { *; }
-keepattributes *Annotation*
-keep public class * extends java.lang.Exception
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}
