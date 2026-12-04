package org.libsdl.app;

/** NARO stub (SDL support not bundled). All input calls are no-ops; CallbackBridge guards them with getSdlEnabled(). */
public final class SDLActivity {
    private SDLActivity() {}
    public static SDLSurface getSDLSurface() { return null; }
    public static void onNativeMouse(int button, int action, float x, float y, boolean relative) {}
    public static void onNativeKeyDown(int keycode) {}
    public static void onNativeKeyUp(int keycode) {}
}
