package net.kdt.pojavlaunch;

import android.content.Context;

/**
 * Exit callback target invoked by `stdio_is.c` (`nominal_exit`) when the JVM or ByteHook exit trap fires.
 * Routes the exit code back to NARO Launcher's active game session listener.
 */
public class ExitActivity {
    public interface ExitListener {
        void onNominalExit(int code, boolean isSignal);
    }

    private static volatile ExitListener sListener;

    public static void setListener(ExitListener listener) {
        sListener = listener;
    }

    @SuppressWarnings("unused")
    public static void showExitMessage(Context ctx, int code, boolean isSignal) {
        ExitListener listener = sListener;
        if (listener != null) {
            listener.onNominalExit(code, isSignal);
        }
    }
}
