package com.minimalos.shell;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Process;
import android.os.StatFs;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.Locale;

/** Informazioni sul dispositivo: identita' OS e hardware/kernel. */
public class AboutActivity extends Activity {

    private int versionTaps;
    private Prefs prefs;
    private LinearLayout container;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);
        Ui.systemBars(this);
        prefs = Prefs.get(this);

        container = findViewById(R.id.container);

        TextView title = new TextView(this);
        title.setText("Informazioni sul dispositivo");
        title.setTextSize(22f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.TEXT);
        container.addView(title);

        buildOsBlock(container);
        buildHardwareBlock(container);
        if (prefs.debugUnlocked()) {
            buildDebugBlock();
        }
    }

    @Override
    public void onBackPressed() {
        finish();
        overridePendingTransition(0, 0);
    }

    private void buildOsBlock(LinearLayout container) {
        LinearLayout block = block(container, "IDENTITA' OS");

        label(block, "Nome OS", "MinimalOS");

        final TextView version = label(block, "Versione OS", BuildConfig.VERSION_NAME);
        version.setOnClickListener(v -> {
            versionTaps++;
            if (versionTaps < 7) {
                return;
            }
            versionTaps = 0;
            if (prefs.debugUnlocked()) {
                Toast.makeText(this, "Modalita' debug gia' attiva", Toast.LENGTH_SHORT).show();
                return;
            }
            prefs.setDebugUnlocked(true);
            buildDebugBlock();
            Toast.makeText(this, "Modalita' debug attiva", Toast.LENGTH_SHORT).show();
        });

        label(block, "RAM usata dall'OS", osMemory());
        label(block, "Uptime di sistema", uptime());
    }

    private void buildHardwareBlock(LinearLayout container) {
        LinearLayout block = block(container, "HARDWARE & KERNEL");

        label(block, "Modello dispositivo", Build.MANUFACTURER + " " + Build.MODEL);
        label(block, "Architettura CPU", TextUtils.join(", ", Build.SUPPORTED_ABIS));
        label(block, "Versione kernel", kernelVersion());
        label(block, "Android base", Build.VERSION.RELEASE + " · API " + Build.VERSION.SDK_INT);
        label(block, "Archiviazione", storage());
        label(block, "Batteria", battery());
    }

    /** Blocco diagnostico mostrato dopo 7 tocchi sulla versione. */
    private void buildDebugBlock() {
        LinearLayout block = block(container, "DEBUG");
        label(block, "PID processo", String.valueOf(Process.myPid()));
        label(block, "Cache icone", IconLoader.get(this).usedMb() + " / " + prefs.cacheMb() + " MB");
        label(block, "APK installato", getApplicationInfo().sourceDir);
    }

    private LinearLayout block(LinearLayout container, String title) {
        TextView header = new TextView(this);
        header.setText(title);
        header.setTextSize(12f);
        header.setTextColor(Ui.TEXT_DIM);
        header.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerParams.topMargin = Ui.dp(this, 26);
        headerParams.bottomMargin = Ui.dp(this, 8);
        container.addView(header, headerParams);

        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setBackgroundColor(Ui.SURFACE);
        int pad = Ui.dp(this, 14);
        block.setPadding(pad, Ui.dp(this, 4), pad, Ui.dp(this, 4));
        container.addView(block, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return block;
    }

    private TextView label(LinearLayout block, String name, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 10);
        row.setPadding(0, pad, 0, pad);

        TextView nameView = new TextView(this);
        nameView.setText(name);
        nameView.setTextSize(12f);
        nameView.setTextColor(Ui.TEXT_DIM);
        row.addView(nameView);

        TextView valueView = new TextView(this);
        valueView.setText(value);
        valueView.setTextSize(14f);
        valueView.setTextColor(Ui.TEXT);
        valueView.setPadding(0, Ui.dp(this, 2), 0, 0);
        row.addView(valueView);

        block.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(this);
        divider.setBackgroundColor(Ui.BORDER);
        block.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.5f))));
        return valueView;
    }

    // --------------------------------------------------------------- Valori

    private String osMemory() {
        try {
            ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            Debug.MemoryInfo[] memory = manager.getProcessMemoryInfo(new int[]{Process.myPid()});
            if (memory != null && memory.length > 0) {
                return (memory[0].getTotalPss() / 1024) + " MB (PSS)";
            }
        } catch (Exception ignored) {
            // lettura non disponibile
        }
        return "n/d";
    }

    private String uptime() {
        long millis = SystemClock.elapsedRealtime();
        long totalSeconds = millis / 1000;
        long days = totalSeconds / 86400;
        long hours = (totalSeconds % 86400) / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        return String.format(Locale.ITALIAN, "%d g %02d h %02d min", days, hours, minutes);
    }

    private String kernelVersion() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/version"))) {
            String line = reader.readLine();
            return line == null ? "n/d" : line.trim();
        } catch (Exception e) {
            return "n/d";
        }
    }

    private String storage() {
        try {
            StatFs stat = new StatFs(getFilesDir().getAbsolutePath());
            long total = stat.getBlockCountLong() * stat.getBlockSizeLong();
            long free = stat.getAvailableBlocksLong() * stat.getBlockSizeLong();
            double totalGb = total / 1073741824.0;
            double freeGb = free / 1073741824.0;
            return String.format(Locale.ITALIAN, "%.1f GB liberi su %.1f GB", freeGb, totalGb);
        } catch (Exception e) {
            return "n/d";
        }
    }

    private String battery() {
        try {
            Intent intent = registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (intent == null) {
                return "n/d";
            }
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            int percent = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
            float temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10f;
            int voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            return String.format(Locale.ITALIAN, "%d%% · %.1f °C · %.2f V",
                    percent, temperature, voltage / 1000f);
        } catch (Exception e) {
            return "n/d";
        }
    }
}
