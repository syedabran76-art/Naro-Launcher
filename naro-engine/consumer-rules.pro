# NARO ENGINE
# Developed by NARO STUDIOS
# A product of NARO STUDIOS
-keep class com.narostudios.engine.launch.NativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
