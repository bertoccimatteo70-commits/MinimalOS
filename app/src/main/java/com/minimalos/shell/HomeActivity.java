package com.minimalos.shell;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HOME / DEFAULT launcher. Nessun servizio, nessun polling: ora, batteria e
 * pacchetti arrivano solo da broadcast di sistema registrati mentre la Home
 * e' in primo piano.
 */
public class HomeActivity extends Activity {

    private static final int DOCK_SLOTS = 4;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.ITALIAN);
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("EEEE d MMMM yyyy", Locale.ITALIAN);

    private Prefs prefs;
    private AppRepository repository;

    private FrameLayout root;
    private TextView clockView;
    private TextView dateView;
    private TextView batteryView;
    private TextView setHomeView;
    private LinearLayout quickBar;
    private LinearLayout dock;

    private GestureDetector gestures;
    private boolean receiversRegistered;
    private boolean appsPrepared;

    /**
     * La Home disegna subito il dock con quattro lookup diretti; l'inventario
     * completo delle app viene preparato qui, dopo il primo frame, per il Drawer.
     */
    private final ExecutorService boot = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "minimalos-startup");
        thread.setDaemon(true);
        return thread;
    });

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                applyBattery(intent);
            } else {
                updateClock();
            }
        }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // Solo invalidamento: la scansione avviene in background.
            repository.invalidate();
            appsPrepared = false;
            buildDock();
            preloadIcons();
            prepareApps();
            updateHomeHint();
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())
                    && prefs.lockScreen()
                    && !isFinishing()) {
                startActivity(new Intent(HomeActivity.this, LockActivity.class));
                overridePendingTransition(0, 0);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = Prefs.get(this);
        repository = AppRepository.get(this);
        IconLoader.get(this).applyBudget(prefs.cacheMb());

        setContentView(R.layout.activity_home);
        Ui.systemBars(this);

        root = findViewById(R.id.root);
        clockView = findViewById(R.id.clock);
        dateView = findViewById(R.id.date);
        batteryView = findViewById(R.id.battery);
        setHomeView = findViewById(R.id.set_home);
        quickBar = findViewById(R.id.quick_bar);
        dock = findViewById(R.id.dock);

        setHomeView.setOnClickListener(v -> openHomeSettings());
        buildQuickBar();
        buildDock();
        updateClock();
        applyBattery(null);
        installGestures();
        Ui.animateIn(this, root);
        root.post(this::prepareApps);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        boot.shutdownNow();
    }

    /** Prepara l'inventario app e il dock iniziale senza bloccare il primo frame. */
    private void prepareApps() {
        if (appsPrepared) {
            return;
        }
        appsPrepared = true;
        final boolean firstRun = !prefs.dockInitialized();
        boot.execute(() -> {
            repository.reloadIfStale(AppRepository.MAX_AGE_MS);
            if (firstRun) {
                repository.ensureDock(prefs);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                buildDock();
                preloadIcons();
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!receiversRegistered) {
            IntentFilter timeFilter = new IntentFilter();
            timeFilter.addAction(Intent.ACTION_TIME_TICK);
            timeFilter.addAction(Intent.ACTION_TIME_CHANGED);
            timeFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            timeFilter.addAction(Intent.ACTION_DATE_CHANGED);
            timeFilter.addAction(Intent.ACTION_BATTERY_CHANGED);
            registerReceiver(timeReceiver, timeFilter);

            IntentFilter packageFilter = new IntentFilter();
            packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
            packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            packageFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
            packageFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
            packageFilter.addDataScheme("package");
            registerReceiver(packageReceiver, packageFilter);

            IntentFilter screenFilter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            registerReceiver(screenReceiver, screenFilter);
            receiversRegistered = true;
        }
        updateClock();
        applyBattery(null);
        buildDock();
        preloadIcons();
        updateHomeHint();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (receiversRegistered) {
            unregisterReceiver(timeReceiver);
            unregisterReceiver(packageReceiver);
            unregisterReceiver(screenReceiver);
            receiversRegistered = false;
        }
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onBackPressed() {
        // La Home e' la radice dell'ambiente operativo: il tasto Indietro non la chiude.
    }

    // ------------------------------------------------------------- Costruzione

    private void installGestures() {
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent start, MotionEvent end, float velocityX, float velocityY) {
                if (start == null || end == null) {
                    return false;
                }
                float dx = end.getX() - start.getX();
                float dy = end.getY() - start.getY();
                if (Math.abs(dy) < Ui.dp(HomeActivity.this, 64)) {
                    return false;
                }
                if (Math.abs(dy) <= Math.abs(dx)) {
                    return false;
                }
                if (dy < 0) {
                    openDrawer();
                    return true;
                }
                if (start.getY() > root.getHeight() / 2f) {
                    openNotifications();
                    return true;
                }
                return false;
            }
        });
        root.setOnTouchListener((view, event) -> gestures.onTouchEvent(event));
    }

    private void buildQuickBar() {
        quickBar.removeAllViews();
        List<String> slots = prefs.quickSlots();
        for (int i = 0; i < 5; i++) {
            final String action = i < slots.size() ? slots.get(i) : QuickActions.TORCH;
            TextView tile = new TextView(this);
            tile.setText(QuickActions.label(action));
            tile.setTextSize(12f);
            tile.setTextColor(Ui.TEXT);
            tile.setLetterSpacing(0.06f);
            tile.setGravity(Gravity.CENTER);
            tile.setBackgroundResource(R.drawable.bg_slot);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, Ui.dp(this, 56), 1f);
            int gap = Ui.dp(this, 2);
            params.setMargins(gap, 0, gap, 0);
            tile.setLayoutParams(params);
            tile.setClickable(true);
            tile.setOnClickListener(v -> QuickActions.run(HomeActivity.this, action));
            tile.setOnLongClickListener(v -> {
                PinGate.gate(HomeActivity.this, () -> {
                    startActivity(new Intent(HomeActivity.this, SettingsActivity.class));
                    overridePendingTransition(0, 0);
                });
                return true;
            });
            quickBar.addView(tile);
        }
    }

    private void buildDock() {
        if (dock == null) {
            return;
        }
        dock.removeAllViews();
        List<String> packages = new ArrayList<>(prefs.dock());
        for (int i = 0; i < DOCK_SLOTS; i++) {
            final String pkg = i < packages.size() ? packages.get(i) : "";
            View item = getLayoutInflater().inflate(R.layout.item_app, dock, false);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            item.setLayoutParams(params);

            ImageView icon = item.findViewById(R.id.icon);
            TextView label = item.findViewById(R.id.label);
            label.setTextSize(prefs.labelSp());

            if (pkg.isEmpty()) {
                label.setText("VUOTO");
                label.setTextColor(Ui.TEXT_DIM);
                icon.setImageResource(android.R.drawable.sym_def_app_icon);
                icon.setAlpha(0.25f);
            } else {
                AppEntry entry = repository.cachedFind(pkg);
                label.setText(entry != null ? entry.label : repository.labelDirect(pkg));
                icon.setTag(pkg);
                Bitmap cached = IconLoader.get(this).peek(pkg);
                if (cached != null) {
                    icon.setImageBitmap(cached);
                } else {
                    icon.setImageResource(android.R.drawable.sym_def_app_icon);
                    final ImageView target = icon;
                    IconLoader.get(this).load(pkg, bitmap -> {
                        if (bitmap != null && pkg.equals(target.getTag())) {
                            target.setImageBitmap(bitmap);
                        }
                    });
                }
                item.setOnClickListener(v -> launchPackage(pkg));
                if (!prefs.dockLocked()) {
                    item.setOnLongClickListener(v -> showDockMenu(pkg, v));
                }
            }
            dock.addView(item);
        }
    }

    /** La Home pre-carica solo il dock: il Drawer carica il resto quando serve. */
    private void preloadIcons() {
        IconLoader.get(this).preload(new ArrayList<>(prefs.dock()));
    }

    // ------------------------------------------------------------------ Stato

    private void updateClock() {
        Date now = Calendar.getInstance().getTime();
        clockView.setText(timeFormat.format(now));
        String date = dateFormat.format(now);
        if (!date.isEmpty()) {
            date = Character.toUpperCase(date.charAt(0)) + date.substring(1);
        }
        dateView.setText(date);
    }

    private void applyBattery(Intent intent) {
        Intent battery = intent;
        if (battery == null) {
            battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        }
        if (battery == null) {
            return;
        }
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int percent = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
        int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        StringBuilder text = new StringBuilder("Batteria ");
        text.append(percent >= 0 ? percent + "%" : "n/d");
        if (charging) {
            text.append("  ·  in carica");
        }
        batteryView.setText(text);
    }

    private void updateHomeHint() {
        boolean isDefault = isDefaultHome();
        setHomeView.setVisibility(isDefault ? View.GONE : View.VISIBLE);
    }

    private boolean isDefaultHome() {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo resolved = getPackageManager()
                    .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            return resolved != null
                    && resolved.activityInfo != null
                    && getPackageName().equals(resolved.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- Azioni

    private void openDrawer() {
        startActivity(new Intent(this, DrawerActivity.class));
        overridePendingTransition(0, 0);
    }

    private void openNotifications() {
        startActivity(new Intent(this, NotificationsActivity.class));
        overridePendingTransition(0, 0);
    }

    private void openHomeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (Exception e) {
            toast("Impostazioni Home non disponibili");
        }
    }

    private void launchPackage(String pkg) {
        Intent intent = repository.launchIntent(pkg);
        if (intent == null) {
            toast("Applicazione non disponibile");
            return;
        }
        try {
            startActivity(intent);
        } catch (Exception e) {
            toast("Impossibile avviare l'applicazione");
        }
    }

    private boolean showDockMenu(final String pkg, View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Rimuovi da Home");
        menu.getMenu().add(0, 2, 1, "Info app");
        menu.getMenu().add(0, 3, 2, "Disinstalla");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    AppRepository.removeFromDock(prefs, pkg);
                    buildDock();
                    toast("Rimosso dalla Home");
                    return true;
                case 2:
                    Ui.openAppInfo(HomeActivity.this, pkg);
                    return true;
                case 3:
                    Ui.uninstall(HomeActivity.this, pkg);
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
        return true;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == QuickActions.REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                QuickActions.toggleTorch(this);
            } else {
                toast("Permesso fotocamera necessario per la torcia");
            }
        }
    }
}
