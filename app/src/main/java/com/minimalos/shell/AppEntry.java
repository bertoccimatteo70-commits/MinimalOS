package com.minimalos.shell;

import java.util.Locale;

/** Voce app del Drawer: nome ed icona reali letti da PackageManager. */
public final class AppEntry {

    public final String label;
    public final String pkg;
    public final String activity;
    public final boolean system;
    /** Chiave precalcolata per il filtro istantaneo del Finder. */
    public final String searchKey;

    public AppEntry(String label, String pkg, String activity, boolean system) {
        this.label = label;
        this.pkg = pkg;
        this.activity = activity;
        this.system = system;
        this.searchKey = label.toLowerCase(Locale.ITALIAN);
    }
}
