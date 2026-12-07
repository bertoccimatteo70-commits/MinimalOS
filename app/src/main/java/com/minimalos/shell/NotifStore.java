package com.minimalos.shell;

import android.app.PendingIntent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Elenco notifiche condiviso tra servizio e pannello minimalista. */
public final class NotifStore {

    public interface Listener {
        void onNotificationsChanged();
    }

    public static final class Item {
        public final String key;
        public final String pkg;
        public final String app;
        public final String title;
        public final String text;
        public final long time;
        public final PendingIntent pendingIntent;

        public Item(String key, String pkg, String app, String title, String text,
                    long time, PendingIntent pendingIntent) {
            this.key = key;
            this.pkg = pkg;
            this.app = app;
            this.title = title;
            this.text = text;
            this.time = time;
            this.pendingIntent = pendingIntent;
        }
    }

    private static final int MAX_ITEMS = 100;
    private static final Object LOCK = new Object();
    private static final List<Item> ITEMS = new ArrayList<>();
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private NotifStore() {
    }

    public static void add(Item item) {
        if (item == null) {
            return;
        }
        synchronized (LOCK) {
            removeSameKey(item.key);
            ITEMS.add(0, item);
            while (ITEMS.size() > MAX_ITEMS) {
                ITEMS.remove(ITEMS.size() - 1);
            }
        }
        fire();
    }

    private static void removeSameKey(String key) {
        for (int i = ITEMS.size() - 1; i >= 0; i--) {
            if (ITEMS.get(i).key.equals(key)) {
                ITEMS.remove(i);
            }
        }
    }

    public static void remove(String key) {
        boolean changed = false;
        synchronized (LOCK) {
            for (int i = ITEMS.size() - 1; i >= 0; i--) {
                if (ITEMS.get(i).key.equals(key)) {
                    ITEMS.remove(i);
                    changed = true;
                }
            }
        }
        if (changed) {
            fire();
        }
    }

    public static void removePackage(String pkg) {
        boolean changed = false;
        synchronized (LOCK) {
            for (int i = ITEMS.size() - 1; i >= 0; i--) {
                if (ITEMS.get(i).pkg.equals(pkg)) {
                    ITEMS.remove(i);
                    changed = true;
                }
            }
        }
        if (changed) {
            fire();
        }
    }

    public static void clear() {
        synchronized (LOCK) {
            ITEMS.clear();
        }
        fire();
    }

    public static List<Item> snapshot() {
        synchronized (LOCK) {
            return new ArrayList<>(ITEMS);
        }
    }

    public static int count() {
        synchronized (LOCK) {
            return ITEMS.size();
        }
    }

    public static void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    private static void fire() {
        for (Listener listener : LISTENERS) {
            try {
                listener.onNotificationsChanged();
            } catch (Exception ignored) {
                // un listener guasto non deve fermare gli altri
            }
        }
    }
}
