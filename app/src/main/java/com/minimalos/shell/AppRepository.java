package com.minimalos.shell;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Inventario delle applicazioni installate.
 *
 * Caricare la lista significa una query del PackageManager e l'etichetta di
 * ogni app: per questo il risultato resta in cache e viene ricostruito solo
 * quando un broadcast di pacchetto la invalida (reload) o quando la copia ha
 * piu' di MAX_AGE_MS (reloadIfStale). Home, Drawer e Debloat condividono la
 * stessa istanza, quindi non si ripete la stessa scansione a ogni schermata.
 */
public final class AppRepository {

    /** Oltre questa eta' la lista viene riletta alla prossima apertura. */
    public static final long MAX_AGE_MS = 30_000L;

    private static final String[] DOCK_CANDIDATES = {
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.messaging",
            "com.google.android.apps.messaging",
            "com.android.camera",
            "com.google.android.GoogleCamera",
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.android.contacts",
            "com.google.android.contacts"
    };

    private static volatile AppRepository instance;

    private final Context app;
    private final PackageManager pm;

    private List<AppEntry> apps = Collections.emptyList();
    private long appsLoadedAt;
    private List<AppEntry> installed = Collections.emptyList();
    private long installedLoadedAt;
    /** Etichette lette direttamente dal PackageManager per il dock. */
    private final Map<String, String> labelCache = new HashMap<>();

    private AppRepository(Context context) {
        app = context.getApplicationContext();
        pm = app.getPackageManager();
    }

    public static AppRepository get(Context context) {
        AppRepository local = instance;
        if (local == null) {
            synchronized (AppRepository.class) {
                local = instance;
                if (local == null) {
                    local = new AppRepository(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    /** Ricarica subito l'elenco delle app avviabili (Drawer). */
    public synchronized void reload() {
        labelCache.clear();
        final Set<String> hidden = Prefs.get(app).hidden();
        List<AppEntry> result = new ArrayList<>();
        try {
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(main, 0);
            if (resolved != null) {
                Set<String> seen = new HashSet<>();
                for (ResolveInfo ri : resolved) {
                    ActivityInfo ai = ri.activityInfo;
                    if (ai == null || ai.packageName == null) {
                        continue;
                    }
                    if (app.getPackageName().equals(ai.packageName)) {
                        continue;
                    }
                    if (hidden.contains(ai.packageName)) {
                        continue;
                    }
                    if (!seen.add(ai.packageName + "/" + ai.name)) {
                        continue;
                    }
                    String label;
                    try {
                        label = String.valueOf(ri.loadLabel(pm));
                    } catch (Exception e) {
                        label = ai.packageName;
                    }
                    boolean system = ai.applicationInfo != null
                            && (ai.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    result.add(new AppEntry(label, ai.packageName, ai.name, system));
                }
            }
        } catch (Exception ignored) {
            // PackageManager non disponibile: si mantiene l'elenco precedente.
        }
        final Collator collator = Collator.getInstance(Locale.ITALIAN);
        collator.setStrength(Collator.PRIMARY);
        Collections.sort(result, (a, b) -> collator.compare(a.label, b.label));
        apps = Collections.unmodifiableList(result);
        appsLoadedAt = SystemClock.elapsedRealtime();
        // I pacchetti potrebbero essere cambiati: invalida anche l'elenco completo.
        installed = Collections.emptyList();
        installedLoadedAt = 0L;
    }

    /** Ricarica solo se la cache e' vuota o piu' vecchia del limite indicato. */
    public synchronized void reloadIfStale(long maxAgeMs) {
        long now = SystemClock.elapsedRealtime();
        if (appsLoadedAt == 0L || now - appsLoadedAt > maxAgeMs) {
            reload();
        }
    }

    public synchronized List<AppEntry> apps() {
        if (appsLoadedAt == 0L) {
            reload();
        }
        return apps;
    }

    public AppEntry find(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return null;
        }
        for (AppEntry entry : apps()) {
            if (entry.pkg.equals(pkg)) {
                return entry;
            }
        }
        return null;
    }

    /** Come find, ma non forza il caricamento dell'inventario (usato dalla Home). */
    public synchronized AppEntry cachedFind(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return null;
        }
        for (AppEntry entry : apps) {
            if (entry.pkg.equals(pkg)) {
                return entry;
            }
        }
        return null;
    }

    /** Etichetta di un singolo pacchetto, senza scansionare tutte le app. */
    public synchronized String labelDirect(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return "";
        }
        String cached = labelCache.get(pkg);
        if (cached != null) {
            return cached;
        }
        String label = pkg;
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            label = String.valueOf(pm.getApplicationLabel(info));
        } catch (Exception ignored) {
            // pacchetto assente: resta il nome del pacchetto
        }
        labelCache.put(pkg, label);
        return label;
    }

    /** Invalida la cache dopo un broadcast di pacchetto, senza scansionare adesso. */
    public synchronized void invalidate() {
        appsLoadedAt = 0L;
        installedLoadedAt = 0L;
        labelCache.clear();
    }

    public String label(String pkg) {
        AppEntry entry = find(pkg);
        return entry != null ? entry.label : labelDirect(pkg);
    }

    public Intent launchIntent(String pkg) {
        try {
            return pm.getLaunchIntentForPackage(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    /** Tutti i pacchetti installati, incluse le app di sistema e quelle nascoste. */
    public synchronized List<AppEntry> allInstalled() {
        long now = SystemClock.elapsedRealtime();
        if (installedLoadedAt != 0L && now - installedLoadedAt <= MAX_AGE_MS) {
            return installed;
        }
        List<AppEntry> result = new ArrayList<>();
        try {
            List<ApplicationInfo> infos = pm.getInstalledApplications(0);
            if (infos != null) {
                for (ApplicationInfo info : infos) {
                    if (app.getPackageName().equals(info.packageName)) {
                        continue;
                    }
                    String label;
                    try {
                        label = String.valueOf(pm.getApplicationLabel(info));
                    } catch (Exception e) {
                        label = info.packageName;
                    }
                    boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    result.add(new AppEntry(label, info.packageName, null, system));
                }
            }
        } catch (Exception ignored) {
            // nessuna visibilita' sui pacchetti
        }
        final Collator collator = Collator.getInstance(Locale.ITALIAN);
        collator.setStrength(Collator.PRIMARY);
        Collections.sort(result, (a, b) -> collator.compare(a.label, b.label));
        installed = Collections.unmodifiableList(result);
        installedLoadedAt = SystemClock.elapsedRealtime();
        return installed;
    }

    /** Compila il dock con 4 app reali alla prima apertura. */
    public void ensureDock(Prefs prefs) {
        if (prefs.dockInitialized()) {
            return;
        }
        List<String> dock = new ArrayList<>();
        for (String candidate : DOCK_CANDIDATES) {
            if (dock.size() >= 4) {
                break;
            }
            try {
                if (pm.getLaunchIntentForPackage(candidate) != null && !dock.contains(candidate)) {
                    dock.add(candidate);
                }
            } catch (Exception ignored) {
                // pacchetto assente
            }
        }
        for (AppEntry entry : apps()) {
            if (dock.size() >= 4) {
                break;
            }
            if (!dock.contains(entry.pkg)) {
                dock.add(entry.pkg);
            }
        }
        prefs.setDock(dock);
        prefs.setDockInitialized();
    }

    public static boolean addToDock(Prefs prefs, String pkg) {
        List<String> dock = new ArrayList<>(prefs.dock());
        if (dock.contains(pkg)) {
            return true;
        }
        if (dock.size() >= 4) {
            return false;
        }
        dock.add(pkg);
        prefs.setDock(dock);
        return true;
    }

    public static void removeFromDock(Prefs prefs, String pkg) {
        List<String> dock = new ArrayList<>(prefs.dock());
        if (dock.remove(pkg)) {
            prefs.setDock(dock);
        }
    }
}
