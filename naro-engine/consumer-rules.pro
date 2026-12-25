# NARO ENGINE
# Developed by NARO STUDIOS
# A product of NARO STUDIOS

-keepattributes *Annotation*, InnerClasses

# JNI classes and callbacks accessed via FindClass / GetStaticMethodID / RegisterNatives
-keep class org.lwjgl.glfw.CallbackBridge { *; }
-keep class org.lwjgl.glfw.CallbackBridge$* { *; }
-keep class net.kdt.pojavlaunch.Logger { *; }
-keep class net.kdt.pojavlaunch.Logger$eventLogListener { *; }
-keep class net.kdt.pojavlaunch.ExitActivity { *; }
-keep class net.kdt.pojavlaunch.ExitActivity$* { *; }
-keep class net.kdt.pojavlaunch.CriticalNativeTest { *; }
-keep class net.kdt.pojavlaunch.utils.JREUtils { *; }
-keep class com.oracle.dalvik.VMLauncher { *; }
-keep class com.narostudios.engine.launch.NativeBridge { *; }

-keepclasseswithmembernames class * {
    native <methods>;
}

# kotlinx.serialization for engine models
-keep,includedescriptorclasses class com.narostudios.engine.**$$serializer { *; }
-keepclassmembers class com.narostudios.engine.** { *** Companion; }
-keepclasseswithmembers class com.narostudios.engine.** { kotlinx.serialization.KSerializer serializer(...); }
