package com.oracle.dalvik;

/**
 * JNI JVM entrypoint compatible with PojavLauncher / Amethyst-Android's `jre_launcher.c` (LGPL-3.0).
 */
public final class VMLauncher {
    private VMLauncher() {
    }

    public static native int launchJVM(String[] args);
}
