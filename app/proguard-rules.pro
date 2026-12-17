# Release build rules. Manifest-declared components are kept by AGP automatically.
-keepattributes SourceFile,LineNumberTable
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
# BunnyTalk: WorkManager stores these class names in its database and re-creates them by name.
-keepnames class com.bunnyos.talk.*Worker
-keep class com.bunnyos.talk.*Worker { <init>(android.content.Context, androidx.work.WorkerParameters); }
# Health Services (steps, heart rate): its lite protobuf messages are read by field name at run time; R8 renames them and every call then fails.
-keep class androidx.health.services.client.proto.** { *; }
-keepclassmembers class * extends androidx.health.services.client.proto.GeneratedMessageLite { <fields>; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
-dontwarn androidx.health.services.client.proto.**
