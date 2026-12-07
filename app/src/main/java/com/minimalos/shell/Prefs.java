package com.minimalos.shell;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Configurazione unica dell'OS, persistita in SharedPreferences.
 * Letture sincrone, scritture apply(): nessun I/O su thread di background.
 */
public final class Prefs {

    public static final int CACHE_MIN_MB = 10;
    public static final int CACHE_MAX_MB = 40;

    private static final String FILE = "minimalos";

    private static final String K_QUICK = "quick_slots";
    private static final String K_DOCK = "dock_apps";
    private static final String K_DOCK_INIT = "dock_initialized";
    private static final String K_GRID = "drawer_grid";
    private static final String K_ICON = "icon_scale";
    private static final String K_ANIM = "animations";
    private static final String K_CACHE = "cache_mb";
    private static final String K_LOCK = "lock_screen";
    private static final String K_DOCK_LOCK = "dock_locked";
    private static final String K_HIDDEN = "hidden_pkgs";
    private static final String K_SILENCED = "silenced_pkgs";
    private static final String K_PIN = "pin_blob";
    private static final String K_DEBUG = "debug_unlocked";

    private static volatile Prefs instance;

    private final SharedPreferences sp;

    private Prefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static Prefs get(Context context) {
        Prefs local = instance;
        if (local == null) {
            synchronized (Prefs.class) {
                local = instance;
                if (local == null) {
                    local = new Prefs(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    // ---------------------------------------------------------------- Home

    public List<String> quickSlots() {
        List<String> slots = split(sp.getString(K_QUICK, "torch,wifi,terminal,files,monitor"));
        while (slots.size() < 5) {
            slots.add("torch");
        }
        return slots;
    }

    public void setQuickSlots(List<String> slots) {
        sp.edit().putString(K_QUICK, join(slots)).apply();
    }

    public List<String> dock() {
        return split(sp.getString(K_DOCK, ""));
    }

    public void setDock(List<String> packages) {
        sp.edit().putString(K_DOCK, join(packages)).apply();
    }

    public boolean dockInitialized() {
        return sp.getBoolean(K_DOCK_INIT, false);
    }

    public void setDockInitialized() {
        sp.edit().putBoolean(K_DOCK_INIT, true).apply();
    }

    public boolean dockLocked() {
        return sp.getBoolean(K_DOCK_LOCK, false);
    }

    public void setDockLocked(boolean locked) {
        sp.edit().putBoolean(K_DOCK_LOCK, locked).apply();
    }

    // -------------------------------------------------------------- Drawer

    /** Formato "colonne x righe": 4x5, 4x6, 5x6. */
    public String grid() {
        return sp.getString(K_GRID, "4x5");
    }

    public void setGrid(String grid) {
        sp.edit().putString(K_GRID, grid).apply();
    }

    public int gridColumns() {
        try {
            return Integer.parseInt(grid().split("x")[0]);
        } catch (Exception e) {
            return 4;
        }
    }

    public String iconScale() {
        return sp.getString(K_ICON, "standard");
    }

    public void setIconScale(String scale) {
        sp.edit().putString(K_ICON, scale).apply();
    }

    public float iconDp() {
        switch (iconScale()) {
            case "small":
                return 42f;
            case "large":
                return 56f;
            default:
                return 48f;
        }
    }

    public float labelSp() {
        switch (iconScale()) {
            case "small":
                return 11f;
            case "large":
                return 13f;
            default:
                return 12f;
        }
    }

    // ------------------------------------------------------- Prestazioni

    public boolean animations() {
        return sp.getBoolean(K_ANIM, true);
    }

    public void setAnimations(boolean enabled) {
        sp.edit().putBoolean(K_ANIM, enabled).apply();
    }

    public int cacheMb() {
        return clamp(sp.getInt(K_CACHE, 40), CACHE_MIN_MB, CACHE_MAX_MB);
    }

    public void setCacheMb(int mb) {
        sp.edit().putInt(K_CACHE, clamp(mb, CACHE_MIN_MB, CACHE_MAX_MB)).apply();
    }

    // ---------------------------------------------------------- Sicurezza

    public boolean lockScreen() {
        return sp.getBoolean(K_LOCK, false);
    }

    public void setLockScreen(boolean enabled) {
        sp.edit().putBoolean(K_LOCK, enabled).apply();
    }

    public String pinBlob() {
        String value = sp.getString(K_PIN, "");
        return value == null ? "" : value;
    }

    public void setPinBlob(String blob) {
        sp.edit().putString(K_PIN, blob).apply();
    }

    public boolean hasPin() {
        return !pinBlob().isEmpty();
    }

    public boolean debugUnlocked() {
        return sp.getBoolean(K_DEBUG, false);
    }

    public void setDebugUnlocked(boolean unlocked) {
        sp.edit().putBoolean(K_DEBUG, unlocked).apply();
    }

    // ---------------------------------------------------- App nascoste

    public Set<String> hidden() {
        return copy(sp.getStringSet(K_HIDDEN, null));
    }

    public void setHidden(Set<String> packages) {
        sp.edit().putStringSet(K_HIDDEN, new LinkedHashSet<>(packages)).apply();
    }

    public void hide(String pkg, boolean hidden) {
        Set<String> set = hidden();
        if (hidden) {
            set.add(pkg);
        } else {
            set.remove(pkg);
        }
        setHidden(set);
    }

    public Set<String> silenced() {
        return copy(sp.getStringSet(K_SILENCED, null));
    }

    public void setSilenced(Set<String> packages) {
        sp.edit().putStringSet(K_SILENCED, new LinkedHashSet<>(packages)).apply();
    }

    public void silence(String pkg, boolean silenced) {
        Set<String> set = silenced();
        if (silenced) {
            set.add(pkg);
        } else {
            set.remove(pkg);
        }
        setSilenced(set);
    }

    // ------------------------------------------------------------ Utils

    private static Set<String> copy(Set<String> source) {
        if (source == null) {
            return new LinkedHashSet<>();
        }
        return new LinkedHashSet<>(source);
    }

    private static List<String> split(String value) {
        List<String> out = new ArrayList<>();
        if (value == null || value.isEmpty()) {
            return out;
        }
        for (String item : value.split(",")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
