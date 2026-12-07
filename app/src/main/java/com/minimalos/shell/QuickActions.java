package com.minimalos.shell;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import java.util.Locale;

/** Azioni della barra rapida: torcia hardware e pannelli di sistema. */
public final class QuickActions {

    public static final String TORCH = "torch";
    public static final String WIFI = "wifi";
    public static final String TERMINAL = "terminal";
    public static final String FILES = "files";
    public static final String MONITOR = "monitor";
    public static final String BLUETOOTH = "bluetooth";
    public static final String DATA = "data";
    public static final String AIRPLANE = "airplane";
    public static final String NOTIFICATIONS = "notifications";
    public static final String SETTINGS_APP = "settings";

    public static final String[] ALL = {
            TORCH, WIFI, TERMINAL, FILES, MONITOR, BLUETOOTH, DATA, AIRPLANE, NOTIFICATIONS, SETTINGS_APP
    };

    public static final int REQ_CAMERA = 77;

    private static boolean torchOn;

    private QuickActions() {
    }

    public static String label(String id) {
        if (id == null) {
            return "";
        }
        switch (id) {
            case TORCH:
                return "TORCIA";
            case WIFI:
                return "WI-FI";
            case TERMINAL:
                return "TERMINALE";
            case FILES:
                return "FILE";
            case MONITOR:
                return "SISTEMA";
            case BLUETOOTH:
                return "BLUETOOTH";
            case DATA:
                return "DATI";
            case AIRPLANE:
                return "AEREO";
            case NOTIFICATIONS:
                return "NOTIFICHE";
            case SETTINGS_APP:
                return "IMPOSTAZIONI";
            default:
                return id.toUpperCase(Locale.ROOT);
        }
    }

    public static void run(Activity activity, String id) {
        if (id == null) {
            return;
        }
        switch (id) {
            case TORCH:
                toggleTorch(activity);
                break;
            case WIFI:
                openPanel(activity, Settings.Panel.ACTION_WIFI, Settings.ACTION_WIRELESS_SETTINGS);
                break;
            case TERMINAL:
                PinGate.gate(activity, () -> {
                    activity.startActivity(new Intent(activity, TerminalActivity.class));
                    activity.overridePendingTransition(0, 0);
                });
                break;
            case FILES:
                PinGate.gate(activity, () -> {
                    activity.startActivity(new Intent(activity, FileManagerActivity.class));
                    activity.overridePendingTransition(0, 0);
                });
                break;
            case MONITOR:
                activity.startActivity(new Intent(activity, SystemMonitorActivity.class));
                activity.overridePendingTransition(0, 0);
                break;
            case BLUETOOTH:
                openSystemScreen(activity, Settings.ACTION_BLUETOOTH_SETTINGS);
                break;
            case DATA:
                openWithFallback(activity, Settings.ACTION_DATA_USAGE_SETTINGS,
                        Settings.ACTION_WIRELESS_SETTINGS);
                break;
            case AIRPLANE:
                openPanel(activity, Settings.ACTION_AIRPLANE_MODE_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS);
                break;
            case NOTIFICATIONS:
                activity.startActivity(new Intent(activity, NotificationsActivity.class));
                activity.overridePendingTransition(0, 0);
                break;
            case SETTINGS_APP:
                PinGate.gate(activity, () -> {
                    activity.startActivity(new Intent(activity, SettingsActivity.class));
                    activity.overridePendingTransition(0, 0);
                });
                break;
            default:
                break;
        }
    }

    public static void toggleTorch(Activity activity) {
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        CameraManager manager = (CameraManager) activity.getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            toast(activity, "Fotocamera non disponibile");
            return;
        }
        try {
            String target = null;
            String fallback = null;
            for (String cameraId : manager.getCameraIdList()) {
                CameraCharacteristics characteristics = manager.getCameraCharacteristics(cameraId);
                Boolean flash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (!Boolean.TRUE.equals(flash)) {
                    continue;
                }
                if (fallback == null) {
                    fallback = cameraId;
                }
                Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    target = cameraId;
                    break;
                }
            }
            if (target == null) {
                target = fallback;
            }
            if (target == null) {
                toast(activity, "Nessun flash disponibile");
                return;
            }
            manager.setTorchMode(target, !torchOn);
            torchOn = !torchOn;
        } catch (Exception e) {
            toast(activity, "Torcia non disponibile");
        }
    }

    public static boolean isTorchOn() {
        return torchOn;
    }

    private static void openSystemScreen(Activity activity, String action) {
        try {
            activity.startActivity(new Intent(action));
        } catch (Exception e) {
            toast(activity, "Pannello non disponibile");
        }
    }

    private static void openWithFallback(Activity activity, String action, String fallbackAction) {
        try {
            activity.startActivity(new Intent(action));
        } catch (Exception e) {
            openSystemScreen(activity, fallbackAction);
        }
    }

    private static void openPanel(Activity activity, String panelAction, String fallbackAction) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                activity.startActivity(new Intent(panelAction));
                return;
            } catch (Exception ignored) {
                // dispositivo senza pannello flottante
            }
        }
        try {
            activity.startActivity(new Intent(fallbackAction));
        } catch (Exception e) {
            toast(activity, "Pannello non disponibile");
        }
    }

    public static void toast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }
}
