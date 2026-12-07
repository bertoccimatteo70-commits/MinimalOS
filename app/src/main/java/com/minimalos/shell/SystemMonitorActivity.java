package com.minimalos.shell;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lettura diretta dei nodi kernel Linux. Il campionamento gira solo mentre
 * l'Activity e' visibile (2 s); a schermata chiusa non resta alcun thread attivo.
 */
public class SystemMonitorActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private TextView ramView;
    private TextView cpuView;
    private TextView thermalView;
    private TextView batteryView;
    private TextView noteView;
    private ListView processesView;
    private ProcAdapter adapter;

    private boolean active;
    private long previousIdle = -1;
    private long previousTotal = -1;
    /** Le etichette delle app non cambiano a ogni campione: si leggono una volta. */
    private final java.util.Map<String, String> labelCache = new java.util.HashMap<>();

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!active) {
                return;
            }
            io.execute(() -> {
                final Stats stats = collect();
                ui.post(() -> {
                    if (!active) {
                        return;
                    }
                    render(stats);
                    ui.postDelayed(tick, 2000);
                });
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_system_monitor);
        Ui.systemBars(this);

        ramView = findViewById(R.id.ram);
        cpuView = findViewById(R.id.cpu);
        thermalView = findViewById(R.id.thermal);
        batteryView = findViewById(R.id.battery);
        noteView = findViewById(R.id.note);
        processesView = findViewById(R.id.processes);

        adapter = new ProcAdapter();
        processesView.setAdapter(adapter);
        processesView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < adapter.getCount()) {
                Ui.openAppInfo(this, adapter.getItem(position).pkg);
            }
        });

        Ui.animateIn(this, findViewById(R.id.root));
    }

    @Override
    protected void onResume() {
        super.onResume();
        active = true;
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        active = false;
        ui.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    // ----------------------------------------------------------- Campioni

    private Stats collect() {
        Stats stats = new Stats();
        readMemory(stats);
        readCpu(stats);
        readFrequencies(stats);
        readThermal(stats);
        readBattery(stats);
        readProcesses(stats);
        return stats;
    }

    private void readMemory(Stats stats) {
        long totalKb = 0;
        long freeKb = 0;
        long availableKb = 0;
        long cachedKb = 0;
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("MemTotal:")) {
                    totalKb = firstNumber(line);
                } else if (line.startsWith("MemFree:")) {
                    freeKb = firstNumber(line);
                } else if (line.startsWith("MemAvailable:")) {
                    availableKb = firstNumber(line);
                } else if (line.startsWith("Cached:")) {
                    cachedKb = firstNumber(line);
                }
            }
        } catch (Exception ignored) {
            // nodo non leggibile
        }
        stats.memTotalKb = totalKb;
        stats.memFreeKb = freeKb;
        stats.memAvailableKb = availableKb > 0 ? availableKb : freeKb;
        stats.memCachedKb = cachedKb;

        try {
            ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            manager.getMemoryInfo(info);
            stats.availBytes = info.availMem;
            stats.totalBytes = info.totalMem;
            stats.lowMemory = info.lowMemory;
        } catch (Exception ignored) {
            // ActivityManager non disponibile
        }
        try {
            ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            Debug.MemoryInfo[] memory = manager.getProcessMemoryInfo(new int[]{Process.myPid()});
            if (memory != null && memory.length > 0) {
                stats.osPssKb = memory[0].getTotalPss();
            }
        } catch (Exception ignored) {
            // lettura PSS non disponibile
        }
    }

    private void readCpu(Stats stats) {
        long idle = 0;
        long total = 0;
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/stat"))) {
            String line = reader.readLine();
            if (line != null && line.startsWith("cpu ")) {
                String[] parts = line.trim().split("\\s+");
                for (int i = 1; i < parts.length && i <= 8; i++) {
                    long value = Long.parseLong(parts[i]);
                    total += value;
                    // Solo il tempo idle vero; iowait conta come CPU occupata.
                    if (i == 4) {
                        idle += value;
                    }
                }
            }
        } catch (Exception ignored) {
            // /proc/stat non leggibile
        }
        if (previousTotal > 0 && total > previousTotal) {
            long deltaTotal = total - previousTotal;
            long deltaIdle = idle - previousIdle;
            stats.cpuPercent = Math.max(0, Math.min(100,
                    (int) Math.round(100.0 * (deltaTotal - deltaIdle) / deltaTotal)));
        }
        previousTotal = total;
        previousIdle = idle;
    }

    private void readFrequencies(Stats stats) {
        int cores = Runtime.getRuntime().availableProcessors();
        List<String> values = new ArrayList<>();
        for (int i = 0; i < Math.min(cores, 8); i++) {
            long current = readLong("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq");
            if (current <= 0) {
                continue;
            }
            values.add("core " + i + " " + (current / 1000) + " MHz");
        }
        stats.cores = cores;
        stats.frequencies = values.isEmpty() ? null : values;
    }

    private void readThermal(Stats stats) {
        float best = -1f;
        File thermal = new File("/sys/class/thermal");
        File[] zones = thermal.listFiles((dir, name) -> name.startsWith("thermal_zone"));
        if (zones != null) {
            for (File zone : zones) {
                long value = readLong(new File(zone, "temp").getAbsolutePath());
                if (value > 0 && value < 150000) {
                    float celsius = value / 1000f;
                    if (celsius > best) {
                        best = celsius;
                    }
                }
            }
        }
        stats.thermalC = best;
    }

    private void readBattery(Stats stats) {
        Intent intent = registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) {
            return;
        }
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        stats.batteryPercent = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
        stats.batteryTempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10f;
        stats.batteryVoltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING:
                stats.batteryStatus = "in carica";
                break;
            case BatteryManager.BATTERY_STATUS_FULL:
                stats.batteryStatus = "carica completa";
                break;
            case BatteryManager.BATTERY_STATUS_DISCHARGING:
                stats.batteryStatus = "in scarica";
                break;
            default:
                stats.batteryStatus = "sconosciuto";
                break;
        }
    }

    private void readProcesses(Stats stats) {
        ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> running = null;
        try {
            running = manager.getRunningAppProcesses();
        } catch (Exception ignored) {
            // limitazione del framework
        }
        List<Proc> processes = new ArrayList<>();
        if (running != null) {
            for (ActivityManager.RunningAppProcessInfo info : running) {
                String pkg = info.processName;
                int colon = pkg.indexOf(':');
                if (colon > 0) {
                    pkg = pkg.substring(0, colon);
                }
                processes.add(new Proc(labelOf(pkg), info.processName, info.pid, importance(info.importance)));
            }
        }
        stats.processes = processes;
    }

    private String labelOf(String pkg) {
        String cached = labelCache.get(pkg);
        if (cached != null) {
            return cached;
        }
        String label = pkg;
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            label = String.valueOf(pm.getApplicationLabel(info));
        } catch (Exception ignored) {
            // pacchetto non visibile: resta il nome del processo
        }
        labelCache.put(pkg, label);
        return label;
    }

    private static String importance(int value) {
        switch (value) {
            case ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND:
                return "in primo piano";
            case ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE:
                return "visibile";
            case ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE:
                return "servizio";
            case ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED:
                return "in cache";
            default:
                return "attivo";
        }
    }

    // ------------------------------------------------------------- Rendering

    private void render(Stats stats) {
        double totalGb = stats.totalBytes > 0
                ? stats.totalBytes / 1073741824.0
                : stats.memTotalKb / 1048576.0;
        double availableGb = stats.totalBytes > 0
                ? stats.availBytes / 1073741824.0
                : stats.memAvailableKb / 1048576.0;
        double usedGb = Math.max(0, totalGb - availableGb);
        ramView.setText(String.format(Locale.ITALIAN,
                "RAM  %.2f / %.2f GB usati · %.2f GB liberi%s\nOS   %d MB (PSS) · cache %.1f GB",
                usedGb, totalGb, availableGb,
                stats.lowMemory ? " · memoria bassa" : "",
                stats.osPssKb, stats.memCachedKb / 1048576.0));

        StringBuilder cpu = new StringBuilder();
        cpu.append("CPU  ").append(stats.cpuPercent).append("% · ")
                .append(stats.cores).append(" core");
        if (stats.frequencies != null && !stats.frequencies.isEmpty()) {
            cpu.append('\n').append(android.text.TextUtils.join(" · ", stats.frequencies));
        }
        cpuView.setText(cpu.toString());

        thermalView.setText(String.format(Locale.ITALIAN,
                "Temperatura  %s",
                stats.thermalC > 0 ? String.format(Locale.ITALIAN, "%.1f °C", stats.thermalC) : "n/d"));

        batteryView.setText(String.format(Locale.ITALIAN,
                "Batteria  %d%% · %.1f V · %.1f °C · %s",
                stats.batteryPercent,
                stats.batteryVoltage / 1000f,
                stats.batteryTempC,
                stats.batteryStatus));

        adapter.setItems(stats.processes);
        if (stats.processes.size() <= 1) {
            noteView.setText("Android espone solo i processi dell'OS. Tocca una voce per aprire Info app e forzare l'arresto.");
        } else {
            noteView.setText("Tocca un processo per aprire Info app e forzare l'arresto.");
        }
    }

    // --------------------------------------------------------------- Utility

    private static long firstNumber(String line) {
        String[] parts = line.trim().split("\\s+");
        for (String part : parts) {
            try {
                return Long.parseLong(part);
            } catch (NumberFormatException ignored) {
                // token non numerico
            }
        }
        return 0;
    }

    private static long readLong(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            String line = reader.readLine();
            return line == null ? 0 : Long.parseLong(line.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static final class Stats {
        long memTotalKb;
        long memFreeKb;
        long memAvailableKb;
        long memCachedKb;
        long totalBytes;
        long availBytes;
        boolean lowMemory;
        long osPssKb;
        int cpuPercent;
        int cores;
        List<String> frequencies;
        float thermalC = -1f;
        int batteryPercent = -1;
        float batteryTempC;
        int batteryVoltage;
        String batteryStatus = "n/d";
        List<Proc> processes = new ArrayList<>();
    }

    private static final class Proc {
        final String label;
        final String pkg;
        final int pid;
        final String importance;

        Proc(String label, String pkg, int pid, String importance) {
            this.label = label;
            this.pkg = pkg;
            this.pid = pid;
            this.importance = importance;
        }
    }

    private final class ProcAdapter extends BaseAdapter {

        private List<Proc> items = new ArrayList<>();

        void setItems(List<Proc> newItems) {
            items = newItems == null ? new ArrayList<>() : newItems;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Proc getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = getLayoutInflater().inflate(R.layout.item_process, parent, false);
            }
            Proc proc = items.get(position);
            TextView name = view.findViewById(R.id.p_name);
            TextView detail = view.findViewById(R.id.p_detail);
            name.setText(proc.label);
            detail.setText(String.format(Locale.ITALIAN,
                    "%s · PID %d · %s", proc.pkg, proc.pid, proc.importance));
            return view;
        }
    }
}
