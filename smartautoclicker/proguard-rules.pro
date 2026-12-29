# Keep `Companion` object fields of serializable classes.
# This avoids serializer lookup through `getDeclaredClasses` as done for named companion objects.
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

# Keep `serializer()` on companion objects (both default and named) of serializable classes.
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep `INSTANCE.serializer()` of serializable objects.
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# For crashlytics
-keepattributes SourceFile,LineNumberTable        # Keep file names and line numbers.
-keep public class * extends java.lang.Exception  # Optional: Keep custom exceptions.

-dontwarn com.google.firebase.crashlytics.ktx.FirebaseCrashlyticsKt
-dontwarn com.google.firebase.ktx.Firebase

# @Serializable and @Polymorphic are used at runtime for polymorphic serialization.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault

-dontwarn okio.**
-dontwarn com.squareup.okhttp3.**
-keep class com.squareup.okhttp3.** { *; }
-keep interface com.squareup.okhttp3.** { *; }
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.ParametersAreNonnullByDefault

-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int d(...);
    public static int v(...);
}

# Shizuku API, server AIDL interfaces, and UserService reflection (S2.2)
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep interface moe.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn rikka.sui.**
-dontwarn moe.shizuku.**

-keep class com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.ShizukuShellUserService { *; }
-keep interface com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.IShizukuShellService { *; }
-keep class com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.IShizukuShellService$* { *; }
-keep class * implements android.os.IInterface {
    <fields>;
    public static ** asInterface(android.os.IBinder);
}

# Wireless Debugging pairing: libadb-android, Conscrypt, BouncyCastle, RemoteInput receiver (S2.3)
-keep class io.github.muntashirakon.adb.** { *; }
-keep interface io.github.muntashirakon.adb.** { *; }
-dontwarn io.github.muntashirakon.adb.**

-keep class org.conscrypt.** { *; }
-keep interface org.conscrypt.** { *; }
-keep class com.android.org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-dontwarn com.android.org.conscrypt.**
-dontwarn dalvik.system.**
-dontwarn sun.security.**

-keep class org.bouncycastle.** { *; }
-keep interface org.bouncycastle.** { *; }
-keep class * extends java.security.Provider { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**

-keep class com.buzbuz.smartautoclicker.core.common.adb.auth.wireless.AdbPairingNotificationReceiver { *; }

# Phase 7 AI Agent ADB control receiver (S7.3)
-keep class com.buzbuz.smartautoclicker.aiagent.AdbControlReceiver { *; }