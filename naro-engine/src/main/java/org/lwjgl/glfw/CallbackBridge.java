package org.lwjgl.glfw;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.CopyOnWriteArrayList;

import dalvik.annotation.optimization.CriticalNative;

/**
 * Android LWJGL3 / GLFW input and window callback bridge compatible with PojavLauncher / Amethyst-Android
 * `input_bridge_v3.c` and Android LWJGL 3.3.3 (LGPL-3.0).
 */
public class CallbackBridge {
    public interface GrabListener {
        void onGrabStateChanged(boolean grabbing);
    }

    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;
    public static final int CLIPBOARD_OPEN = 2002;

    public static volatile int windowWidth = 0;
    public static volatile int windowHeight = 0;
    public static volatile int physicalWidth = 0;
    public static volatile int physicalHeight = 0;
    public static float mouseX = 0f;
    public static float mouseY = 0f;
    public static volatile boolean holdingAlt = false;
    public static volatile boolean holdingCapslock = false;
    public static volatile boolean holdingCtrl = false;
    public static volatile boolean holdingNumlock = false;
    public static volatile boolean holdingShift = false;

    private static volatile boolean isGrabbing = false;
    private static volatile float sAndroidDpi = 320f;
    private static volatile Context sAppContext = null;
    private static final CopyOnWriteArrayList<GrabListener> grabListeners = new CopyOnWriteArrayList<>();

    public static final ByteBuffer sGamepadButtonBuffer;
    public static final FloatBuffer sGamepadAxisBuffer;

    static {
        ByteBuffer btn = nativeCreateGamepadButtonBuffer();
        sGamepadButtonBuffer = (btn != null ? btn : ByteBuffer.allocateDirect(16)).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer axis = nativeCreateGamepadAxisBuffer();
        sGamepadAxisBuffer = (axis != null ? axis : ByteBuffer.allocateDirect(24)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
    }

    public static void setAppContext(Context context) {
        sAppContext = context != null ? context.getApplicationContext() : null;
    }

    public static void setAndroidDpi(float dpi) {
        if (dpi > 0f) sAndroidDpi = dpi;
    }

    public static void addGrabListener(GrabListener listener) {
        if (listener != null && !grabListeners.contains(listener)) {
            grabListeners.add(listener);
        }
    }

    public static void removeGrabListener(GrabListener listener) {
        grabListeners.remove(listener);
    }

    public static boolean isGrabbing() {
        return isGrabbing;
    }

    public static void sendCursorPos(float x, float y) {
        mouseX = x;
        mouseY = y;
        nativeSendCursorPos(x, y);
    }

    public static void sendMouseButton(int button, boolean isDown, int mods) {
        nativeSendMouseButton(button, isDown ? 1 : 0, mods);
    }

    public static void sendKeycode(int keycode, char keychar, int scancode, int modifiers, boolean isDown) {
        if (keycode != 0) {
            nativeSendKey(keycode, scancode, isDown ? 1 : 0, modifiers);
        }
        if (isDown && !Character.isISOControl(keychar)) {
            nativeSendCharMods(keychar, modifiers);
            nativeSendChar(keychar);
        }
    }

    public static void sendChar(char keychar, int modifiers) {
        nativeSendCharMods(keychar, modifiers);
        nativeSendChar(keychar);
    }

    public static void sendCodepoint(int codepoint, int modifiers) {
        if (!Character.isValidCodePoint(codepoint) || codepoint == 0) return;
        for (char c : Character.toChars(codepoint)) {
            nativeSendCharMods(c, modifiers);
            nativeSendChar(c);
        }
    }

    public static void sendScroll(double xoffset, double yoffset) {
        nativeSendScroll(xoffset, yoffset);
    }

    public static void sendUpdateWindowSize(int w, int h) {
        if (w <= 0 || h <= 0) return;
        windowWidth = w;
        windowHeight = h;
        nativeSendScreenSize(w, h);
    }

    // ---- Callbacks invoked from input_bridge_v3.c ----

    @SuppressWarnings("unused")
    public static String accessAndroidClipboard(int type, String copy) {
        Context ctx = sAppContext;
        if (ctx == null) return null;
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return null;
            if (type == CLIPBOARD_COPY && copy != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Minecraft", copy));
                return null;
            } else if (type == CLIPBOARD_PASTE) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence text = clip.getItemAt(0).coerceToText(ctx);
                    return text != null ? text.toString() : null;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @SuppressWarnings("unused")
    public static void onGrabStateChanged(boolean grabbing) {
        isGrabbing = grabbing;
        for (GrabListener listener : grabListeners) {
            listener.onGrabStateChanged(grabbing);
        }
    }

    @SuppressWarnings("unused")
    public static void onDirectInputEnable() {
        // Direct gamepad input notification from native bridge
    }

    @SuppressWarnings("unused")
    public static float getAndroidDPI() {
        return sAndroidDpi;
    }

    @SuppressWarnings("unused")
    public static boolean notifyLauncher(int type, int[] args) {
        return false;
    }

    // ---- CriticalNative methods registered by input_bridge_v3.c ----
    @CriticalNative public static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);
    @CriticalNative public static native boolean nativeSendChar(char codepoint);
    @CriticalNative public static native boolean nativeSendCharMods(char codepoint, int mods);
    @CriticalNative public static native void nativeSendKey(int key, int scancode, int action, int mods);
    @CriticalNative public static native void nativeSendCursorPos(float x, float y);
    @CriticalNative public static native void nativeSendMouseButton(int button, int action, int mods);
    @CriticalNative public static native void nativeSendScroll(double xoffset, double yoffset);
    @CriticalNative public static native void nativeSendScreenSize(int width, int height);

    // ---- Standard JNI methods in input_bridge_v3.c ----
    public static native boolean nativeSetInputReady(boolean inputReady);
    public static native void nativeSetGrabbing(boolean grabbing);
    public static native float nativeGetAndroidDPI();
    public static native boolean nativeNotifyLauncher(int type, int[] action);
    public static native void nativeSendCursorEnter(int entered);
    public static native void nativeSetWindowAttrib(int attrib, int value);
    public static native ByteBuffer nativeCreateGamepadButtonBuffer();
    public static native ByteBuffer nativeCreateGamepadAxisBuffer();
    public static native void nativeClipboard(int type, byte[] copy);
    public static native void nativeAttachThreadToOther(boolean isAndroid, boolean isUsePush);
    public static native boolean nativeRecoverScreen();
    public static native void nativePutFps(int fps);
}
