package net.kdt.pojavlaunch;

import dalvik.annotation.optimization.CriticalNative;

/**
 * Probed by `input_bridge_v3.c` to detect @CriticalNative support on the Android ART runtime (LGPL-3.0).
 */
public class CriticalNativeTest {
    public static void invokeTest() {
        testCriticalNative(0, 0);
    }

    @CriticalNative
    private static native void testCriticalNative(int arg0, int arg1);
}
