package com.minimalos.shell;

import android.app.Notification;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

/**
 * Servizio passivo: il framework consegna le notifiche gia' esistenti e i nuovi
 * eventi. Nessun polling, nessun wake lock.
 */
public class NotifListenerService extends NotificationListenerService {

    private static NotifListenerService instance;

    public static NotifListenerService get() {
        return instance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        rebuild();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn != null) {
            ingest(sbn);
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null) {
            NotifStore.remove(sbn.getKey());
        }
    }

    private void rebuild() {
        NotifStore.clear();
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) {
                for (StatusBarNotification sbn : active) {
                    ingest(sbn);
                }
            }
        } catch (Exception ignored) {
            // nessuna autorizzazione di lettura
        }
    }

    private void ingest(StatusBarNotification sbn) {
        try {
            String pkg = sbn.getPackageName();
            if (pkg == null || getPackageName().equals(pkg)) {
                return;
            }
            if (sbn.isOngoing()) {
                return;
            }
            if (Prefs.get(this).silenced().contains(pkg)) {
                return;
            }
            Notification notification = sbn.getNotification();
            if (notification == null) {
                return;
            }
            Bundle extras = notification.extras;
            if (extras == null) {
                return;
            }
            CharSequence title = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence text = extras.getCharSequence(Notification.EXTRA_TEXT);
            if (text == null) {
                text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            }
            if (text == null) {
                text = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT);
            }
            if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) {
                return;
            }
            NotifStore.add(new NotifStore.Item(
                    sbn.getKey(),
                    pkg,
                    appLabel(pkg),
                    title == null ? "" : title.toString(),
                    text == null ? "" : text.toString(),
                    sbn.getPostTime() <= 0 ? System.currentTimeMillis() : sbn.getPostTime(),
                    notification.contentIntent));
        } catch (Exception ignored) {
            // notifica malformata: viene scartata
        }
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(info));
        } catch (Exception e) {
            return pkg;
        }
    }

    public void cancelKey(String key) {
        try {
            cancelNotification(key);
        } catch (Exception ignored) {
            // servizio non piu' connesso
        }
    }

    public void cancelAllKeys() {
        try {
            cancelAllNotifications();
        } catch (Exception ignored) {
            // servizio non piu' connesso
        }
    }
}
