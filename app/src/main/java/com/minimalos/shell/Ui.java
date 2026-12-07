package com.minimalos.shell;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.Toast;

/** Costanti visive, animazioni sobrie e azioni comuni alle schermate. */
public final class Ui {

    public static final int BG = 0xFF000000;
    public static final int SURFACE = 0xFF121212;
    public static final int BORDER = 0xFF222222;
    public static final int TEXT = 0xFFFFFFFF;
    public static final int TEXT_DIM = 0xFFAAAAAA;

    public static final int ANIM_MS = 120;

    private Ui() {
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** Barre di sistema nere, nessuna trasparenza. */
    public static void systemBars(Activity activity) {
        Window window = activity.getWindow();
        window.setStatusBarColor(BG);
        window.setNavigationBarColor(BG);
        View decor = window.getDecorView();
        decor.setSystemUiVisibility(0);
    }

    /**
     * Comparsa sobria: opacita' e 8dp di traslazione, 120 ms, decelerazione lineare.
     * Disattivabile dalle impostazioni.
     */
    public static void animateIn(Context context, View view) {
        if (view == null) {
            return;
        }
        if (!Prefs.get(context).animations()) {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            return;
        }
        view.setAlpha(0f);
        view.setTranslationY(dp(context, 8));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ANIM_MS)
                .setInterpolator(new DecelerateInterpolator(1.2f))
                .start();
    }

    /** Info app di sistema per un pacchetto. */
    public static void openAppInfo(Context context, String pkg) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", pkg, null));
            context.startActivity(intent);
        } catch (Exception e) {
            toast(context, "Info app non disponibili");
        }
    }

    /** Disinstallazione delegata al framework Android. */
    public static void uninstall(Context context, String pkg) {
        try {
            context.startActivity(new Intent(Intent.ACTION_DELETE,
                    Uri.fromParts("package", pkg, null)));
        } catch (Exception e) {
            toast(context, "Disinstallazione non disponibile");
        }
    }

    public static void toast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }
}
