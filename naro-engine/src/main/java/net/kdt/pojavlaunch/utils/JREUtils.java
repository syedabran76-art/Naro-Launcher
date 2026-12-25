package net.kdt.pojavlaunch.utils;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Core PojavLauncher / Amethyst-Android JNI runtime bridge (LGPL-3.0).
 * Loads `libexithook.so`, `libpojavexec.so`, and `libpojavexec_awt.so` and manages
 * Bionic linker `LD_LIBRARY_PATH` updates, JRE `.so` preloading, EGL bridge surface, and ByteHook exit traps.
 */
public final class JREUtils {
    private static final String TAG = "PojavJREUtils";
    private static volatile boolean sLibrariesLoaded = false;

    private JREUtils() {
    }

    public static synchronized boolean ensureLibrariesLoaded() {
        if (sLibrariesLoaded) return true;
        try {
            try {
                System.loadLibrary("bytehook");
            } catch (UnsatisfiedLinkError ignored) {
                // bytehook may also be resolved via DT_NEEDED of exithook
            }
            System.loadLibrary("exithook");
            System.loadLibrary("pojavexec");
            System.loadLibrary("pojavexec_awt");
            sLibrariesLoaded = true;
            return true;
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "Failed to load Pojav/Amethyst native libraries", e);
            return false;
        }
    }

    public static void initJavaRuntime(File jreHome, String ldLibraryPath) {
        ensureLibrariesLoaded();
        setLdLibraryPath(ldLibraryPath);

        dlopen(findInLdLibPath(ldLibraryPath, "libjli.so"));
        String jvmPath = findInLdLibPath(ldLibraryPath, "libjvm.so");
        if (jvmPath == null || !dlopen(jvmPath)) {
            File jvm = findFileRecursive(jreHome, "libjvm.so");
            if (jvm != null) dlopen(jvm.getAbsolutePath());
        }
        dlopen(findInLdLibPath(ldLibraryPath, "libverify.so"));
        dlopen(findInLdLibPath(ldLibraryPath, "libjava.so"));
        dlopen(findInLdLibPath(ldLibraryPath, "libnet.so"));
        dlopen(findInLdLibPath(ldLibraryPath, "libnio.so"));
        dlopen(findInLdLibPath(ldLibraryPath, "libawt.so"));
        dlopen(findInLdLibPath(ldLibraryPath, "libawt_headless.so"));
        dlopen(findInLdLibPath(ldLibraryPath, "libfreetype.so"));
        dlopen(findInLdLibPath(ldLibraryPath, "libfontmanager.so"));

        for (File f : locateLibs(jreHome)) {
            if ("libjvm.so".equals(f.getName())) continue;
            dlopen(f.getAbsolutePath());
        }
    }

    public static String findInLdLibPath(String ldLibraryPath, String libName) {
        if (ldLibraryPath != null) {
            for (String dir : ldLibraryPath.split(":")) {
                if (dir.isEmpty()) continue;
                File candidate = new File(dir, libName);
                if (candidate.isFile()) return candidate.getAbsolutePath();
            }
        }
        return libName;
    }

    private static File findFileRecursive(File dir, String name) {
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File c : children) {
            if (c.isFile() && name.equals(c.getName())) return c;
            if (c.isDirectory()) {
                File found = findFileRecursive(c, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static List<File> locateLibs(File root) {
        List<File> out = new ArrayList<>();
        File[] children = root.listFiles();
        if (children == null) return out;
        for (File f : children) {
            if (f.isFile() && f.getName().endsWith(".so")) {
                out.add(f);
            } else if (f.isDirectory()) {
                out.addAll(locateLibs(f));
            }
        }
        return out;
    }

    public static native int chdir(String path);
    public static native boolean dlopen(String libPath);
    public static native long dlopenHandle(String libPath);
    public static native int closeDl(long handle);
    public static native String getLastError();
    public static native void setLdLibraryPath(String ldLibraryPath);
    public static native void setupBridgeWindow(Object surface);
    public static native void releaseBridgeWindow();
    public static native void shutdownGraphics();
    public static native void initializeHooks();
    public static native void setupExitMethod(Context context);
    public static native void setupBridgeSurfaceAWT(long surface);
    public static native int[] renderAWTScreenFrame();
}
