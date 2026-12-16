# Release build rules. Manifest-declared components are kept by AGP automatically.
-keepattributes SourceFile,LineNumberTable
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
# BunnyTalk: WorkManager stores these class names in its database and re-creates them by name.
-keepnames class com.bunnyos.talk.*Worker
-keep class com.bunnyos.talk.*Worker { <init>(android.content.Context, androidx.work.WorkerParameters); }
