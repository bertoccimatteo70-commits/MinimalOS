package com.minimalos.shell;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.biometrics.BiometricPrompt;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Schermata di blocco minimale: nessun contenuto privato delle notifiche. */
public class LockActivity extends Activity {

    private static final int REQ_KEYGUARD = 501;

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.ITALIAN);
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("EEEE d MMMM", Locale.ITALIAN);
    private final NotifStore.Listener storeListener = this::updateNotifications;

    private TextView clockView;
    private TextView dateView;
    private TextView batteryView;
    private TextView notifView;

    private boolean authenticating;
    private boolean registered;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                updateBattery(intent);
            } else {
                updateClock();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        setContentView(R.layout.activity_lock);
        Ui.systemBars(this);

        clockView = findViewById(R.id.clock);
        dateView = findViewById(R.id.date);
        batteryView = findViewById(R.id.battery);
        notifView = findViewById(R.id.notif);
        TextView torch = findViewById(R.id.torch);
        TextView unlockHint = findViewById(R.id.unlock_hint);

        torch.setOnClickListener(v -> QuickActions.toggleTorch(this));
        unlockHint.setOnClickListener(v -> unlock());

        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent start, MotionEvent end, float velocityX, float velocityY) {
                if (start != null && end != null && end.getY() - start.getY() < -Ui.dp(LockActivity.this, 60)) {
                    unlock();
                    return true;
                }
                return false;
            }
        });
        findViewById(R.id.root).setOnTouchListener((view, event) -> gestures.onTouchEvent(event));

        updateClock();
        updateBattery(null);
        updateNotifications();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!registered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            filter.addAction(Intent.ACTION_BATTERY_CHANGED);
            registerReceiver(batteryReceiver, filter);
            NotifStore.addListener(storeListener);
            registered = true;
        }
        updateClock();
        updateBattery(null);
        updateNotifications();
        Ui.animateIn(this, findViewById(R.id.root));
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (registered) {
            unregisterReceiver(batteryReceiver);
            NotifStore.removeListener(storeListener);
            registered = false;
        }
    }

    @Override
    public void onBackPressed() {
        // Il blocco non si chiude con Indietro.
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_KEYGUARD && resultCode == RESULT_OK) {
            finish();
        }
    }

    // ------------------------------------------------------------- Stato

    private void updateClock() {
        Date now = Calendar.getInstance().getTime();
        clockView.setText(timeFormat.format(now));
        String date = dateFormat.format(now);
        if (!date.isEmpty()) {
            date = Character.toUpperCase(date.charAt(0)) + date.substring(1);
        }
        dateView.setText(date);
    }

    private void updateBattery(Intent intent) {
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
        batteryView.setText(percent >= 0 ? percent + "%" : "");
    }

    private void updateNotifications() {
        int count = NotifStore.count();
        if (count == 0) {
            notifView.setText("Nessuna notifica in attesa");
        } else {
            notifView.setText(count + (count == 1 ? " notifica in attesa" : " notifiche in attesa"));
        }
    }

    // ----------------------------------------------------------- Sblocco

    private void unlock() {
        if (authenticating) {
            return;
        }
        if (PinGate.hasPin(this)) {
            PinGate.ask(this, this::finish);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            authenticating = true;
            try {
                BiometricPrompt prompt = new BiometricPrompt.Builder(this)
                        .setTitle("MinimalOS")
                        .setSubtitle("Autenticazione richiesta")
                        .setNegativeButton("PIN DI SISTEMA", getMainExecutor(),
                                (dialog, which) -> {
                                    authenticating = false;
                                    systemCredential();
                                })
                        .build();
                prompt.authenticate(new CancellationSignal(), getMainExecutor(),
                        new BiometricPrompt.AuthenticationCallback() {
                            @Override
                            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                                authenticating = false;
                                finish();
                            }

                            @Override
                            public void onAuthenticationError(int errorCode, CharSequence errString) {
                                authenticating = false;
                                systemCredential();
                            }
                        });
                return;
            } catch (Exception ignored) {
                authenticating = false;
            }
        }
        systemCredential();
    }

    private void systemCredential() {
        if (PinGate.deviceSecure(this)) {
            PinGate.keyguardRequest(this, REQ_KEYGUARD);
            return;
        }
        finish();
    }
}
