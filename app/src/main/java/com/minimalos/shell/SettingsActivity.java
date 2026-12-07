package com.minimalos.shell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Impostazioni dell'OS. La prima voce inizia a meta' schermo. */
public class SettingsActivity extends Activity {

    private Prefs prefs;
    private LinearLayout container;
    private boolean resumedBefore;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        Ui.systemBars(this);

        prefs = Prefs.get(this);
        container = findViewById(R.id.container);
        buildUi();
        Ui.animateIn(this, container);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Il primo onResume segue onCreate, che ha gia' costruito la UI: evitare
        // di ricreare tutte le righe una seconda volta all'apertura.
        if (resumedBefore) {
            buildUi();
        }
        resumedBefore = true;
    }

    @Override
    public void onBackPressed() {
        finish();
        overridePendingTransition(0, 0);
    }

    // ------------------------------------------------------------- Struttura

    private void buildUi() {
        container.removeAllViews();
        addHeader();

        category("SCHERMATA HOME & DRAWER");
        row("Griglia Drawer", prefs.grid().replace("x", " × "), v -> chooseGrid());
        row("Dimensione icone e testo", scaleLabel(), v -> chooseScale());
        row("Tasti rapidi Home", quickSummary(), v -> editQuickSlots());
        toggle("Blocca layout Dock", "Impedisce modifiche al dock dalla Home",
                prefs.dockLocked(), (button, checked) -> prefs.setDockLocked(checked));

        category("GESTIONE APP & DEBLOAT");
        row("App installate", prefs.hidden().size() + " app nascoste dal Drawer",
                v -> startActivity(new Intent(this, BloatwareActivity.class)));

        category("NOTIFICHE & FILTRI");
        row("Accesso notifiche",
                !NotifBridge.available()
                        ? "Edizione standard · richiede l'edizione completa"
                        : (listenerEnabled() ? "Servizio attivo" : "Servizio non attivo · tocca per abilitarlo"),
                v -> openListenerSettings());
        row("App silenziate", prefs.silenced().size() + " pacchetti", v -> manageSilenced());

        category("SICUREZZA, BLOCCO & CRITTOGRAFIA");
        toggle("Schermata di blocco", "Blocco minimale al risveglio dello schermo",
                prefs.lockScreen(), (button, checked) -> prefs.setLockScreen(checked));
        row("PIN interno",
                prefs.hasPin() ? "Attivo per Terminale, File Manager e Impostazioni" : "Nessun PIN impostato",
                v -> pinMenu());
        row("Sicurezza di sistema", "Impostazioni di sicurezza Android",
                v -> openSystemPanel(Settings.ACTION_SECURITY_SETTINGS));

        category("PRESTAZIONI & MEMORIA");
        cacheRow();
        row("Libera memoria ora",
                "Cache icone: " + IconLoader.get(this).usedMb() + " MB usati",
                v -> freeMemory());
        toggle("Animazioni sistema", "120 ms, disattivabili",
                prefs.animations(), (button, checked) -> prefs.setAnimations(checked));

        category("SISTEMA & BACKUP");
        row("OS predefinito", "Selettore Home di Android",
                v -> openSystemPanel(Settings.ACTION_HOME_SETTINGS));
        row("Rete e Internet", "Wi-Fi, dati mobili, rete",
                v -> openSystemPanel(Settings.ACTION_WIRELESS_SETTINGS));
        row("Batteria", "Consumo e risparmio energetico",
                v -> openSystemPanel(Intent.ACTION_POWER_USAGE_SUMMARY));
        row("Archiviazione", "Memoria interna e scheda SD",
                v -> openSystemPanel(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
        row("Display", "Luminosita', timeout, frequenza",
                v -> openSystemPanel(Settings.ACTION_DISPLAY_SETTINGS));
        row("Opzioni sviluppatore", "Debug USB e limiti processi",
                v -> openSystemPanel(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        row("Esporta backup cifrato", "AES-256 in /sdcard/" + BackupManager.FILE_NAME,
                v -> exportBackup());
        row("Importa backup cifrato", "Ripristina la configurazione",
                v -> importBackup());

        category("INFORMAZIONI");
        row("Informazioni sul dispositivo", "Identita' OS, kernel e hardware",
                v -> startActivity(new Intent(this, AboutActivity.class)));
    }

    private void addHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        int half = getResources().getDisplayMetrics().heightPixels / 2;
        header.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, half));
        header.setPadding(0, Ui.dp(this, 40), 0, 0);

        TextView title = new TextView(this);
        title.setText("Impostazioni");
        title.setTextSize(22f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.TEXT);
        header.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("MinimalOS · " + BuildConfig.VERSION_NAME);
        subtitle.setTextSize(12f);
        subtitle.setTextColor(Ui.TEXT_DIM);
        subtitle.setPadding(0, Ui.dp(this, 4), 0, 0);
        header.addView(subtitle);

        container.addView(header);
    }

    private void category(String label) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(12f);
        view.setTextColor(Ui.TEXT_DIM);
        view.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(this, 26);
        params.bottomMargin = Ui.dp(this, 8);
        container.addView(view, params);
    }

    private LinearLayout baseRow(String title, String summary) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundColor(Ui.SURFACE);
        int pad = Ui.dp(this, 14);
        row.setPadding(pad, pad, pad, pad);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(16f);
        titleView.setTextColor(Ui.TEXT);
        row.addView(titleView);

        if (summary != null && !summary.isEmpty()) {
            TextView summaryView = new TextView(this);
            summaryView.setText(summary);
            summaryView.setTextSize(12f);
            summaryView.setTextColor(Ui.TEXT_DIM);
            summaryView.setPadding(0, Ui.dp(this, 3), 0, 0);
            row.addView(summaryView);
        }

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(this, 1);
        container.addView(row, params);
        return row;
    }

    private void row(String title, String summary, View.OnClickListener click) {
        LinearLayout row = baseRow(title, summary);
        if (click != null) {
            row.setClickable(true);
            row.setOnClickListener(click);
        }
    }

    private void toggle(String title, String summary, boolean checked,
                        CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundColor(Ui.SURFACE);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 14);
        row.setPadding(pad, pad, pad, pad);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(16f);
        titleView.setTextColor(Ui.TEXT);
        texts.addView(titleView);

        if (summary != null && !summary.isEmpty()) {
            TextView summaryView = new TextView(this);
            summaryView.setText(summary);
            summaryView.setTextSize(12f);
            summaryView.setTextColor(Ui.TEXT_DIM);
            summaryView.setPadding(0, Ui.dp(this, 3), 0, 0);
            texts.addView(summaryView);
        }

        Switch toggle = new Switch(this);
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(listener);

        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(toggle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(this, 1);
        container.addView(row, params);
    }

    private void cacheRow() {
        LinearLayout row = baseRow("Tetto cache icone",
                prefs.cacheMb() + " MB · usati " + IconLoader.get(this).usedMb() + " MB");
        SeekBar bar = new SeekBar(this);
        bar.setMax(Prefs.CACHE_MAX_MB - Prefs.CACHE_MIN_MB);
        bar.setProgress(prefs.cacheMb() - Prefs.CACHE_MIN_MB);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                int mb = Prefs.CACHE_MIN_MB + progress;
                prefs.setCacheMb(mb);
                IconLoader.get(SettingsActivity.this).applyBudget(mb);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        row.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ---------------------------------------------------------------- Voci

    private String scaleLabel() {
        switch (prefs.iconScale()) {
            case "small":
                return "Piccolo";
            case "large":
                return "Grande";
            default:
                return "Standard";
        }
    }

    private String quickSummary() {
        StringBuilder sb = new StringBuilder();
        List<String> slots = prefs.quickSlots();
        for (int i = 0; i < slots.size(); i++) {
            if (i > 0) {
                sb.append(" · ");
            }
            sb.append(QuickActions.label(slots.get(i)));
        }
        return sb.toString();
    }

    private void chooseGrid() {
        final String[] values = {"4x5", "4x6", "5x6"};
        final String[] labels = {"4 × 5", "4 × 6", "5 × 6"};
        int selected = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(prefs.grid())) {
                selected = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Griglia Drawer")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    prefs.setGrid(values[which]);
                    dialog.dismiss();
                    buildUi();
                })
                .show();
    }

    private void chooseScale() {
        final String[] values = {"small", "standard", "large"};
        final String[] labels = {"Piccolo", "Standard", "Grande"};
        int selected = 1;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(prefs.iconScale())) {
                selected = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Dimensione icone e testo")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    prefs.setIconScale(values[which]);
                    // La dimensione in pixel e' cambiata: svuota la cache icone.
                    IconLoader.get(this).applyBudget(prefs.cacheMb());
                    dialog.dismiss();
                    buildUi();
                })
                .show();
    }

    private void editQuickSlots() {
        final List<String> slots = new ArrayList<>(prefs.quickSlots());
        while (slots.size() < 5) {
            slots.add(QuickActions.TORCH);
        }
        String[] labels = new String[5];
        for (int i = 0; i < 5; i++) {
            labels[i] = "Slot " + (i + 1) + ": " + QuickActions.label(slots.get(i));
        }
        new AlertDialog.Builder(this)
                .setTitle("Tasti rapidi Home")
                .setItems(labels, (dialog, which) -> chooseAction(slots, which))
                .show();
    }

    private void chooseAction(final List<String> slots, final int index) {
        final String[] ids = QuickActions.ALL;
        String[] labels = new String[ids.length];
        for (int i = 0; i < ids.length; i++) {
            labels[i] = QuickActions.label(ids[i]);
        }
        new AlertDialog.Builder(this)
                .setTitle("Slot " + (index + 1))
                .setItems(labels, (dialog, which) -> {
                    slots.set(index, ids[which]);
                    prefs.setQuickSlots(slots);
                    buildUi();
                })
                .show();
    }

    private void pinMenu() {
        if (!prefs.hasPin()) {
            PinGate.setPinDialog(this, this::buildUi);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("PIN interno")
                .setItems(new String[]{"Cambia PIN", "Rimuovi PIN"}, (dialog, which) -> {
                    if (which == 0) {
                        PinGate.setPinDialog(this, this::buildUi);
                    } else {
                        PinGate.clearPin(this);
                        toast("PIN rimosso");
                        buildUi();
                    }
                })
                .show();
    }

    private void manageSilenced() {
        final List<String> packages = new ArrayList<>(prefs.silenced());
        if (packages.isEmpty()) {
            toast("Nessuna app silenziata");
            return;
        }
        String[] labels = new String[packages.size()];
        for (int i = 0; i < packages.size(); i++) {
            labels[i] = AppRepository.get(this).label(packages.get(i)) + "\n" + packages.get(i);
        }
        new AlertDialog.Builder(this)
                .setTitle("App silenziate")
                .setItems(labels, (dialog, which) -> {
                    prefs.silence(packages.get(which), false);
                    toast("Notifiche riattivate");
                    buildUi();
                })
                .show();
    }

    private void freeMemory() {
        IconLoader.get(this).evictAll();
        toast("Cache icone liberata");
        buildUi();
    }

    private void exportBackup() {
        try {
            File file = BackupManager.export(this);
            toast("Backup esportato: " + file.getAbsolutePath());
        } catch (Exception e) {
            toast("Errore: " + e.getMessage());
        }
    }

    private void importBackup() {
        new AlertDialog.Builder(this)
                .setTitle("Importare il backup?")
                .setMessage("La configurazione attuale verra' sostituita dal contenuto di "
                        + BackupManager.FILE_NAME + ".")
                .setPositiveButton("IMPORTA", (dialog, which) -> {
                    try {
                        BackupManager.importFrom(this);
                        toast("Configurazione importata");
                        buildUi();
                    } catch (Exception e) {
                        toast("Errore: " + e.getMessage());
                    }
                })
                .setNegativeButton("ANNULLA", null)
                .show();
    }

    private void openListenerSettings() {
        if (!NotifBridge.available()) {
            toast("Edizione standard: le notifiche richiedono MinimalOS-full.apk");
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            toast("Impostazioni notifiche non disponibili");
        }
    }

    private void openSystemPanel(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Exception e) {
            toast("Pannello non disponibile su questo dispositivo");
        }
    }

    private boolean listenerEnabled() {
        if (!NotifBridge.available()) {
            return false;
        }
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(getPackageName());
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
