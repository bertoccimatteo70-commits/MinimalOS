package com.minimalos.shell;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.text.InputType;
import android.util.Base64;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** PIN interno per proteggere Terminale, File Manager e Impostazioni. */
public final class PinGate {

    private static final int ITERATIONS = 120000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;

    private PinGate() {
    }

    public static boolean hasPin(Context context) {
        return Prefs.get(context).hasPin();
    }

    public static void setPin(Context context, String pin) throws Exception {
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        byte[] hash = derive(pin, salt);
        String blob = Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + Base64.encodeToString(hash, Base64.NO_WRAP);
        byte[] sealed = Crypto.encrypt(blob.getBytes("UTF-8"));
        Prefs.get(context).setPinBlob(Base64.encodeToString(sealed, Base64.NO_WRAP));
    }

    public static void clearPin(Context context) {
        Prefs.get(context).setPinBlob("");
    }

    public static boolean verify(Context context, String pin) {
        String stored = Prefs.get(context).pinBlob();
        if (stored.isEmpty()) {
            return false;
        }
        try {
            byte[] sealed = Base64.decode(stored, Base64.NO_WRAP);
            String blob = new String(Crypto.decrypt(sealed), "UTF-8");
            String[] parts = blob.split(":");
            if (parts.length != 2) {
                return false;
            }
            byte[] salt = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] expected = Base64.decode(parts[1], Base64.NO_WRAP);
            byte[] actual = derive(pin, salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] derive(String pin, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    /** Esegue l'azione solo dopo il PIN, se configurato. */
    public static void gate(Activity activity, Runnable action) {
        if (!hasPin(activity)) {
            action.run();
            return;
        }
        ask(activity, action);
    }

    public static void ask(Activity activity, Runnable onSuccess) {
        EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("PIN");
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.TEXT_DIM);
        LinearLayout box = new LinearLayout(activity);
        int pad = Ui.dp(activity, 20);
        box.setPadding(pad, Ui.dp(activity, 8), pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("PIN di sicurezza")
                .setView(box)
                .setPositiveButton("SBLOCCA", null)
                .setNegativeButton("ANNULLA", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String pin = input.getText().toString().trim();
            if (verify(activity, pin)) {
                dialog.dismiss();
                if (onSuccess != null) {
                    onSuccess.run();
                }
            } else {
                input.setText("");
                Toast.makeText(activity, "PIN errato", Toast.LENGTH_SHORT).show();
            }
        }));
        dialog.show();
    }

    /** Imposta il PIN (due campi: PIN e conferma). */
    public static void setPinDialog(Activity activity, Runnable onDone) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(activity, 20);
        box.setPadding(pad, Ui.dp(activity, 8), pad, 0);

        EditText first = new EditText(activity);
        first.setHint("Nuovo PIN (4-12 cifre)");
        first.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        first.setTextColor(Ui.TEXT);
        first.setHintTextColor(Ui.TEXT_DIM);

        EditText second = new EditText(activity);
        second.setHint("Conferma PIN");
        second.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        second.setTextColor(Ui.TEXT);
        second.setHintTextColor(Ui.TEXT_DIM);

        box.addView(first);
        box.addView(second);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("PIN interno")
                .setView(box)
                .setPositiveButton("SALVA", null)
                .setNegativeButton("ANNULLA", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = first.getText().toString().trim();
            String b = second.getText().toString().trim();
            if (a.length() < 4 || a.length() > 12) {
                Toast.makeText(activity, "Il PIN deve avere 4-12 cifre", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!a.equals(b)) {
                Toast.makeText(activity, "I PIN non coincidono", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                setPin(activity, a);
                dialog.dismiss();
                Toast.makeText(activity, "PIN impostato", Toast.LENGTH_SHORT).show();
                if (onDone != null) {
                    onDone.run();
                }
            } catch (Exception e) {
                Toast.makeText(activity, "Errore: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }));
        dialog.show();
    }

    public static boolean deviceSecure(Context context) {
        KeyguardManager manager = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        return manager != null && manager.isDeviceSecure();
    }

    public static void keyguardRequest(Activity activity, int requestCode) {
        KeyguardManager manager = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
        if (manager == null) {
            return;
        }
        android.content.Intent intent = manager.createConfirmDeviceCredentialIntent(
                "MinimalOS", "Autenticazione richiesta");
        if (intent != null) {
            activity.startActivityForResult(intent, requestCode);
        }
    }
}
