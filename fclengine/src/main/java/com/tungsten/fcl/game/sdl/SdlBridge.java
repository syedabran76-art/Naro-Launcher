package com.tungsten.fcl.game.sdl;

/**
 * NARO stub: SDL3 launcher integration is NOT bundled. markSdlInitialized() returns true so the vendored
 * CallbackBridge attempts System.loadLibrary("SDL3"), which fails, and the notification is honestly reported
 * back to the JVM as unhandled (returns false).
 */
public final class SdlBridge {
    private static volatile boolean initialized;
    private static volatile boolean enabled;

    private SdlBridge() {}

    public static boolean markSdlInitialized() {
        if (initialized) return false;
        initialized = true;
        return true;
    }

    public static void clearSdlInitialized() { initialized = false; }

    public static boolean setupJNI() { return false; }

    public static void setSdlEnabled(boolean value) { enabled = value; }

    public static boolean getSdlEnabled() { return enabled; }
}
