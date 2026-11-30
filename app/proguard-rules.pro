# RedShift R8 rules.
#
# Most libraries ship their own consumer rules (OkHttp, WorkManager, AndroidX, the olcRTC
# gomobile AAR keeps go.** and mobile.**). The rules below cover what R8 cannot see.

# JNI: libsingbox.so and libcloexec.so resolve these by their exact class and method names
# (Java_com_example_service_SingBoxNative_start, ...). The default config keeps native method
# names; this also pins the class names and the bridges' Kotlin objects.
-keep class com.example.service.SingBoxNative { *; }
-keep class com.example.service.CloexecNative { *; }

# Implementations of gomobile callback interfaces are invoked from Go through JNI.
-keep class * implements mobile.SessionListener { *; }
-keep class * implements mobile.SocketProtector { *; }
-keep class * implements mobile.LogWriter { *; }

# OkHttp 4.10 probes optional TLS providers that are not on Android (newer OkHttp ships these).
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# Room databases (WorkManager's WorkDatabase_Impl) are created reflectively through their
# no-arg constructor. R8 full mode drops it unless kept explicitly (0.3.25 crashed on start).
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# Readable crash stack traces in diagnostics; the mapping file is produced per release.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
