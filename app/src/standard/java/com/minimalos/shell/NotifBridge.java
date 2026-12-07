package com.minimalos.shell;

/**
 * Edizione standard: il NotificationListenerService non esiste nell'APK, quindi
 * non c'e' nulla da cancellare e la UI mostra l'avviso di edizione.
 */
final class NotifBridge {

    static boolean available() {
        return false;
    }

    static void cancel(String key) {
        // nessun servizio notifiche in questa edizione
    }

    static void cancelAll() {
        // nessun servizio notifiche in questa edizione
    }
}
