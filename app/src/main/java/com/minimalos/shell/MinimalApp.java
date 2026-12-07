package com.minimalos.shell;

import android.app.Application;

/**
 * Punto di ingresso dell'ambiente operativo.
 * Nessun servizio, nessun thread e nessuna inizializzazione pesante all'avvio:
 * la Home deve comparire immediatamente.
 */
public class MinimalApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        // Applica il tetto cache icone scelto dall'utente.
        Prefs prefs = Prefs.get(this);
        IconLoader.get(this).applyBudget(prefs.cacheMb());
    }
}
