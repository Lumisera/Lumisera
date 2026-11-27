-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod

-keep class com.lumisera.downloader.nativecore.** { *; }
-keep class com.lumisera.downloader.DownloadService { *; }
-keep class com.lumisera.downloader.MainActivity { *; }
-keep class com.sun.jna.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.internal.**
-dontwarn sun.misc.**
-dontwarn sun.nio.ch.**
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window
