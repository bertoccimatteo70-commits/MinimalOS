package com.minimalos.shell;

/** Ponte verso il servizio notifiche disponibile solo nell'edizione completa. */
final class NotifBridge {

    static boolean available() {
        return true;
    }

    static void cancel(String key) {
        NotifListenerService service = NotifListenerService.get();
        if (service != null) {
            service.cancelKey(key);
        }
    }

    static void cancelAll() {
        NotifListenerService service = NotifListenerService.get();
        if (service != null) {
            service.cancelAllKeys();
        }
    }
}
