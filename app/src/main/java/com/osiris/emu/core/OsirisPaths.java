package com.osiris.emu.core;

import android.os.Environment;

/** Where Osiris puts what it hands to the user, unless another folder was chosen. */
public final class OsirisPaths {
    public static final String DEFAULT_OSIRIS_PATH = Environment.getExternalStorageDirectory().getPath() + "/Osiris";
    public static final String DEFAULT_SHORTCUT_EXPORT_PATH = DEFAULT_OSIRIS_PATH + "/Shortcuts";
    public static final String DEFAULT_WINE_DEBUG_CHANNELS = "warn,err,fixme";

    private OsirisPaths() {}
}
