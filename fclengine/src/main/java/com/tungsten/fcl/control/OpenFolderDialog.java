package com.tungsten.fcl.control;

import android.util.Log;
import com.tungsten.fcllibrary.component.FCLActivity;

/** NARO stub: opening folders from inside the game is not supported. */
public final class OpenFolderDialog {
    private final String path;
    public OpenFolderDialog(FCLActivity activity, String path) { this.path = path; }
    public void show() { Log.w("NaroEngine", "openLink(folder) ignored: " + path); }
}
