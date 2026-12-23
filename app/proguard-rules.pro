-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn retrofit2.**

-keepclassmembers class * {
    @com.squareup.moshi.Json *;
}
-keep class com.ska.phone.core.webrtc.network.** { *; }

-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

-keep class kotlinx.serialization.** { *; }
