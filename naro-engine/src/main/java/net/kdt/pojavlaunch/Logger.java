package net.kdt.pojavlaunch;

/**
 * Real-time native stdio pipe logger compatible with PojavLauncher / Amethyst-Android `stdio_is.c` (LGPL-3.0).
 */
public class Logger {
    public interface eventLogListener {
        void onEventLogged(String text);
    }

    public static native void begin(String logPath);
    public static native void appendToLog(String text);
    public static native void setLogListener(eventLogListener listener);
}
