package com.tungsten.fcl;

import android.app.Activity;
import android.content.Context;

/**
 * NARO stub replacing FoldCraftLauncher's application class. The vendored bridge only needs the current
 * foreground game activity and an application context. Set via {@link #attach}.
 */
public final class FCLApp {
    private static volatile Activity activity;
    private static volatile Context appContext;

    private FCLApp() {}

    public static void attach(Activity a) {
        activity = a;
        appContext = a == null ? appContext : a.getApplicationContext();
    }

    public static void detach(Activity a) {
        if (activity == a) activity = null;
    }

    public static Activity getActivity() { return activity; }

    public static Context getAppContext() { return appContext; }
}
