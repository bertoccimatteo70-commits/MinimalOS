package com.minimalos.shell;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Terminale nativo collegato a /system/bin/sh su thread dedicato.
 * Buffer circolare di 10.000 righe, font monospace bianco su nero.
 */
public class TerminalActivity extends Activity {

    private static final int MAX_LINES = 10000;
    /** Righe rimosse in blocco quando il buffer supera il tetto. */
    private static final int TRIM_CHUNK = 512;
    /** Cronologia comandi della sessione: limite per non crescere senza fine. */
    private static final int MAX_HISTORY = 200;
    /** Intervallo minimo tra due refresh della ListView. */
    private static final long FLUSH_MS = 40L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<String> history = new ArrayList<>();
    private final List<String> buffer = new ArrayList<>();
    private final Object pendingLock = new Object();
    private final List<String> pending = new ArrayList<>();
    private boolean flushScheduled;
    private volatile boolean destroyed;

    private ListView output;
    private EditText input;
    private ArrayAdapter<String> lines;

    private Process shell;
    private BufferedWriter shellInput;
    private Thread readerThread;
    private volatile boolean shellAlive;
    private int historyIndex;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_terminal);
        Ui.systemBars(this);

        output = findViewById(R.id.output);
        input = findViewById(R.id.input);
        lines = new ArrayAdapter<>(this, R.layout.item_line, buffer);
        output.setAdapter(lines);

        buildKeyBar();

        input.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                sendCommand();
                return true;
            }
            return false;
        });
        input.setOnKeyListener((view, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) {
                return false;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                historyUp();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                historyDown();
                return true;
            }
            return false;
        });

        startShell();
        input.requestFocus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        ui.removeCallbacksAndMessages(null);
        synchronized (pendingLock) {
            pending.clear();
        }
        try {
            if (shellInput != null) {
                shellInput.close();
            }
        } catch (Exception ignored) {
            // stream gia' chiuso
        }
        if (shell != null) {
            shell.destroy();
        }
        shellAlive = false;
        if (readerThread != null) {
            readerThread.interrupt();
        }
    }

    // ---------------------------------------------------------------- Shell

    private void startShell() {
        try {
            ProcessBuilder builder = new ProcessBuilder("/system/bin/sh");
            builder.redirectErrorStream(true);
            shell = builder.start();
            shellInput = new BufferedWriter(new OutputStreamWriter(shell.getOutputStream()));
            shellAlive = true;
            readerThread = new Thread(this::pump, "minimalos-shell");
            readerThread.setDaemon(true);
            readerThread.start();
            appendLine("MinimalOS · /system/bin/sh");
            appendLine("Scrivi un comando e premi Invio. CTRL+C interrompe la shell.");
        } catch (Exception e) {
            shellAlive = false;
            appendLine("[impossibile avviare la shell: " + e.getMessage() + "]");
        }
    }

    private void pump() {
        Process process = shell;
        if (process == null) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                appendLine(line);
            }
        } catch (Exception ignored) {
            // shell terminata
        } finally {
            shellAlive = false;
            appendLine("[shell terminata]");
        }
    }

    private void sendCommand() {
        String command = input.getText().toString();
        input.setText("");
        appendLine("$ " + command);
        if (!command.trim().isEmpty()
                && (history.isEmpty() || !history.get(history.size() - 1).equals(command))) {
            if (history.size() >= MAX_HISTORY) {
                history.remove(0);
            }
            history.add(command);
        }
        historyIndex = history.size();
        try {
            if (!shellAlive || shellInput == null) {
                startShell();
            }
            if (shellInput != null) {
                shellInput.write(command);
                shellInput.write("\n");
                shellInput.flush();
            }
        } catch (Exception e) {
            appendLine("[errore invio: " + e.getMessage() + "]");
        }
    }

    private void interrupt() {
        appendLine("^C");
        Process process = shell;
        if (process == null) {
            return;
        }
        int pid = pidOf(process);
        if (pid > 0) {
            try {
                Runtime.getRuntime().exec(new String[]{"kill", "-2", String.valueOf(pid)});
                return;
            } catch (Exception ignored) {
                // fallback: riavvio shell
            }
        }
        restartShell();
    }

    private void restartShell() {
        try {
            if (shell != null) {
                shell.destroy();
            }
        } catch (Exception ignored) {
            // gia' terminata
        }
        shellAlive = false;
        startShell();
    }

    private static int pidOf(Process process) {
        try {
            Field field = process.getClass().getDeclaredField("pid");
            field.setAccessible(true);
            Object value = field.get(process);
            return value instanceof Integer ? (Integer) value : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    // -------------------------------------------------------------- Buffer

    /**
     * Accoda una riga e pianifica un solo refresh ogni FLUSH_MS: un comando che
     * stampa migliaia di righe non crea migliaia di Runnable e di ridisegni.
     */
    private void appendLine(final String line) {
        if (destroyed) {
            return;
        }
        synchronized (pendingLock) {
            pending.add(line == null ? "" : line);
            if (flushScheduled) {
                return;
            }
            flushScheduled = true;
        }
        ui.postDelayed(this::flushPending, FLUSH_MS);
    }

    private void flushPending() {
        final List<String> batch;
        synchronized (pendingLock) {
            if (pending.isEmpty()) {
                flushScheduled = false;
                return;
            }
            batch = new ArrayList<>(pending);
            pending.clear();
            flushScheduled = false;
        }
        if (destroyed) {
            return;
        }
        buffer.addAll(batch);
        if (buffer.size() > MAX_LINES) {
            int excess = buffer.size() - MAX_LINES + TRIM_CHUNK;
            buffer.subList(0, Math.min(excess, buffer.size())).clear();
        }
        lines.notifyDataSetChanged();
        output.setSelection(Math.max(0, buffer.size() - 1));
    }

    // ---------------------------------------------------------------- Tasti

    private void buildKeyBar() {
        LinearLayout keys = findViewById(R.id.keys);
        String[] labels = {"TAB", "CTRL+C", "ESC", "SU", "GIU", "PULISCI"};
        View.OnClickListener[] actions = {
                v -> complete(),
                v -> interrupt(),
                v -> input.setText(""),
                v -> historyUp(),
                v -> historyDown(),
                v -> clearOutput()
        };
        for (int i = 0; i < labels.length; i++) {
            TextView key = new TextView(this);
            key.setText(labels[i]);
            key.setTextSize(12f);
            key.setTextColor(Ui.TEXT);
            key.setGravity(Gravity.CENTER);
            key.setBackgroundResource(R.drawable.bg_slot);
            key.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            params.rightMargin = Ui.dp(this, 6);
            key.setLayoutParams(params);
            key.setOnClickListener(actions[i]);
            keys.addView(key);
        }
    }

    private void clearOutput() {
        synchronized (pendingLock) {
            pending.clear();
        }
        buffer.clear();
        lines.notifyDataSetChanged();
    }

    private void historyUp() {
        if (history.isEmpty()) {
            return;
        }
        historyIndex = Math.max(0, historyIndex - 1);
        input.setText(history.get(historyIndex));
        input.setSelection(input.getText().length());
    }

    private void historyDown() {
        if (history.isEmpty()) {
            return;
        }
        historyIndex = Math.min(history.size(), historyIndex + 1);
        if (historyIndex >= history.size()) {
            input.setText("");
        } else {
            input.setText(history.get(historyIndex));
            input.setSelection(input.getText().length());
        }
    }

    /** Completamento nomi file relativo alla radice, come la cwd della shell. */
    private void complete() {
        String text = input.getText().toString();
        int space = text.lastIndexOf(' ');
        String token = space >= 0 ? text.substring(space + 1) : text;
        if (token.isEmpty()) {
            return;
        }
        String directoryPart = "";
        String namePart = token;
        int slash = token.lastIndexOf('/');
        if (slash >= 0) {
            directoryPart = token.substring(0, slash + 1);
            namePart = token.substring(slash + 1);
        }
        File directory = new File(directoryPart.isEmpty() ? "/" : directoryPart);
        String[] names = directory.list();
        if (names == null) {
            return;
        }
        List<String> matches = new ArrayList<>();
        for (String name : names) {
            if (name.startsWith(namePart)) {
                matches.add(name);
            }
        }
        if (matches.isEmpty()) {
            return;
        }
        if (matches.size() == 1) {
            String match = matches.get(0);
            File resolved = new File(directory, match);
            String completed = directoryPart + match + (resolved.isDirectory() ? "/" : " ");
            input.setText(text.substring(0, text.length() - token.length()) + completed);
            input.setSelection(input.getText().length());
        } else {
            appendLine(android.text.TextUtils.join("  ", matches));
        }
    }
}
