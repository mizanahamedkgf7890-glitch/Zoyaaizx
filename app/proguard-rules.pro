# Keep ZOYA AI BuildConfig, Services, and Compose runtime stable under R8 shrinking
-keepattributes SourceFile,LineNumberTable
-keep class com.zoya.ai.BuildConfig { *; }
-keep class com.zoya.ai.service.** { *; }
-keepclassmembers class com.zoya.ai.model.** { *; }
-dontwarn org.json.**
