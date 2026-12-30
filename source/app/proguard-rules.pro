-keep class com.swoft.androidmc.nativebridge.NativeCore { *; }
-keep class com.swoft.androidmc.nativebridge.LaunchLogCallback { *; }
-keep class com.swoft.androidmc.nativebridge.ClipboardBridge { *; }
-keep class * implements com.swoft.androidmc.nativebridge.LaunchLogCallback { *; }
-keep class * implements com.swoft.androidmc.nativebridge.ClipboardBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
