package com.minimalos.shell;

import android.content.Context;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Esporta e importa la configurazione in un unico file cifrato AES-256-GCM. */
public final class BackupManager {

    public static final String FILE_NAME = "os_backup.enc";
    private static final int FORMAT = 1;

    private BackupManager() {
    }

    public static File export(Context context) throws Exception {
        Prefs prefs = Prefs.get(context);
        JSONObject root = new JSONObject();
        root.put("format", FORMAT);
        root.put("saved_at", System.currentTimeMillis());
        root.put("dock", toArray(prefs.dock()));
        root.put("quick", toArray(prefs.quickSlots()));
        root.put("grid", prefs.grid());
        root.put("icon_scale", prefs.iconScale());
        root.put("animations", prefs.animations());
        root.put("cache_mb", prefs.cacheMb());
        root.put("lock_screen", prefs.lockScreen());
        root.put("dock_locked", prefs.dockLocked());
        root.put("hidden", toArray(new ArrayList<>(prefs.hidden())));
        root.put("silenced", toArray(new ArrayList<>(prefs.silenced())));

        byte[] encrypted = Crypto.encrypt(root.toString().getBytes(StandardCharsets.UTF_8));
        File target = new File(Environment.getExternalStorageDirectory(), FILE_NAME);
        try {
            Crypto.writeAll(target, encrypted);
            return target;
        } catch (Exception e) {
            File fallbackDir = context.getExternalFilesDir(null);
            if (fallbackDir == null) {
                fallbackDir = context.getFilesDir();
            }
            File fallback = new File(fallbackDir, FILE_NAME);
            Crypto.writeAll(fallback, encrypted);
            return fallback;
        }
    }

    public static int importFrom(Context context) throws Exception {
        File target = new File(Environment.getExternalStorageDirectory(), FILE_NAME);
        if (!target.exists()) {
            File fallbackDir = context.getExternalFilesDir(null);
            if (fallbackDir != null) {
                File fallback = new File(fallbackDir, FILE_NAME);
                if (fallback.exists()) {
                    target = fallback;
                }
            }
        }
        if (!target.exists()) {
            throw new java.io.FileNotFoundException("Nessun backup in " + FILE_NAME);
        }
        byte[] plain = Crypto.decrypt(Crypto.readAll(target));
        JSONObject root = new JSONObject(new String(plain, StandardCharsets.UTF_8));
        Prefs prefs = Prefs.get(context);
        if (root.has("dock")) {
            prefs.setDock(fromArray(root.getJSONArray("dock")));
            prefs.setDockInitialized();
        }
        if (root.has("quick")) {
            prefs.setQuickSlots(fromArray(root.getJSONArray("quick")));
        }
        if (root.has("grid")) {
            prefs.setGrid(root.getString("grid"));
        }
        if (root.has("icon_scale")) {
            prefs.setIconScale(root.getString("icon_scale"));
        }
        if (root.has("animations")) {
            prefs.setAnimations(root.getBoolean("animations"));
        }
        if (root.has("cache_mb")) {
            prefs.setCacheMb(root.getInt("cache_mb"));
        }
        if (root.has("lock_screen")) {
            prefs.setLockScreen(root.getBoolean("lock_screen"));
        }
        if (root.has("dock_locked")) {
            prefs.setDockLocked(root.getBoolean("dock_locked"));
        }
        if (root.has("hidden")) {
            Set<String> hidden = new LinkedHashSet<>(fromArray(root.getJSONArray("hidden")));
            prefs.setHidden(hidden);
        }
        if (root.has("silenced")) {
            Set<String> silenced = new LinkedHashSet<>(fromArray(root.getJSONArray("silenced")));
            prefs.setSilenced(silenced);
        }
        AppRepository.get(context).reload();
        IconLoader.get(context).applyBudget(prefs.cacheMb());
        return root.optInt("format", 0);
    }

    private static JSONArray toArray(List<String> values) {
        JSONArray array = new JSONArray();
        for (String value : values) {
            array.put(value);
        }
        return array;
    }

    private static List<String> fromArray(JSONArray array) {
        List<String> out = new ArrayList<>();
        if (array == null) {
            return out;
        }
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, "");
            if (!value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }
}
