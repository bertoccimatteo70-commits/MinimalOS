package com.minimalos.shell;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.MimeTypeMap;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Esplora risorse completo su java.io.File + FileShareProvider. */
public class FileManagerActivity extends Activity {

    private static final int REQ_STORAGE = 91;

    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALIAN);

    private File current;
    private File clipboard;
    private boolean cut;
    private List<File> entries = new ArrayList<>();
    private boolean resumedBefore;

    /** Copie, eliminazioni e cifratura fuori dal thread principale. */
    private final ExecutorService io = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "minimalos-files");
        thread.setDaemon(true);
        return thread;
    });

    private ListView list;
    private LinearLayout crumbs;
    private TextView emptyView;
    private TextView grantView;
    private FileAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_file_manager);
        Ui.systemBars(this);

        list = findViewById(R.id.list);
        crumbs = findViewById(R.id.crumbs);
        emptyView = findViewById(R.id.empty);
        grantView = findViewById(R.id.grant);

        adapter = new FileAdapter();
        list.setAdapter(adapter);

        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < entries.size()) {
                File file = entries.get(position);
                if (file.isDirectory()) {
                    load(file);
                } else {
                    openFile(file);
                }
            }
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < entries.size()) {
                showFileMenu(entries.get(position));
            }
            return true;
        });

        findViewById(R.id.btn_up).setOnClickListener(v -> {
            File parent = current == null ? null : current.getParentFile();
            if (parent != null) {
                load(parent);
            }
        });
        findViewById(R.id.btn_root).setOnClickListener(v -> chooseRoot());
        findViewById(R.id.btn_new).setOnClickListener(v -> createFolder());
        findViewById(R.id.btn_paste).setOnClickListener(v -> paste());
        grantView.setOnClickListener(v -> requestStorage());

        load(initialDirectory());
        Ui.animateIn(this, findViewById(R.id.root));
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateGrant();
        // onCreate ha gia' caricato la cartella iniziale: nessuna doppia scansione.
        if (resumedBefore && current != null) {
            load(current);
        }
        resumedBefore = true;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    private File initialDirectory() {
        if (hasStorageAccess()) {
            return Environment.getExternalStorageDirectory();
        }
        File external = getExternalFilesDir(null);
        return external != null ? external : getFilesDir();
    }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void updateGrant() {
        grantView.setVisibility(hasStorageAccess() ? View.GONE : View.VISIBLE);
    }

    private void requestStorage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                return;
            } catch (Exception ignored) {
                // alcuni dispositivi non espongono la schermata
            }
        }
        requestPermissions(new String[]{
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
        }, REQ_STORAGE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE) {
            updateGrant();
            load(initialDirectory());
        }
    }

    // ----------------------------------------------------------- Navigazione

    private void load(File directory) {
        if (directory == null) {
            return;
        }
        current = directory;
        File[] files = directory.listFiles();
        List<File> result = new ArrayList<>();
        if (files != null) {
            Collections.addAll(result, files);
            Collections.sort(result, (a, b) -> {
                if (a.isDirectory() != b.isDirectory()) {
                    return a.isDirectory() ? -1 : 1;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            });
        }
        entries = result;
        adapter.notifyDataSetChanged();
        emptyView.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
        list.setVisibility(result.isEmpty() ? View.GONE : View.VISIBLE);
        buildCrumbs();
    }

    private void buildCrumbs() {
        crumbs.removeAllViews();
        if (current == null) {
            return;
        }
        String full = current.getAbsolutePath();
        crumbs.addView(crumb("/", new File("/")));
        StringBuilder accumulator = new StringBuilder();
        for (String part : full.split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            accumulator.append('/').append(part);
            TextView separator = new TextView(this);
            separator.setText(" / ");
            separator.setTextSize(12f);
            separator.setTextColor(Ui.TEXT_DIM);
            crumbs.addView(separator);
            crumbs.addView(crumb(part, new File(accumulator.toString())));
        }
    }

    private TextView crumb(String label, final File target) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(12f);
        view.setTextColor(Ui.TEXT);
        view.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        view.setOnClickListener(v -> {
            if (target.isDirectory()) {
                load(target);
            }
        });
        return view;
    }

    private void chooseRoot() {
        final List<File> roots = new ArrayList<>();
        roots.add(Environment.getExternalStorageDirectory());
        File[] external = getExternalFilesDirs(null);
        if (external != null) {
            for (File dir : external) {
                if (dir == null) {
                    continue;
                }
                File volume = dir;
                for (int i = 0; i < 3 && volume != null; i++) {
                    volume = volume.getParentFile();
                }
                if (volume != null && volume.canRead() && !roots.contains(volume)) {
                    roots.add(volume);
                }
            }
        }
        String[] labels = new String[roots.size()];
        for (int i = 0; i < roots.size(); i++) {
            labels[i] = roots.get(i).getAbsolutePath();
        }
        new AlertDialog.Builder(this)
                .setTitle("Radice")
                .setItems(labels, (dialog, which) -> load(roots.get(which)))
                .show();
    }

    // --------------------------------------------------------------- Azioni

    private void createFolder() {
        final EditText input = new EditText(this);
        input.setHint("Nome cartella");
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.TEXT_DIM);
        new AlertDialog.Builder(this)
                .setTitle("Nuova cartella")
                .setView(input)
                .setPositiveButton("CREA", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast("Nome non valido");
                        return;
                    }
                    File target = new File(current, name);
                    if (target.exists()) {
                        toast("Esiste gia'");
                        return;
                    }
                    if (target.mkdirs()) {
                        toast("Cartella creata");
                        load(current);
                    } else {
                        toast("Impossibile creare la cartella");
                    }
                })
                .setNegativeButton("ANNULLA", null)
                .show();
    }

    private void paste() {
        if (clipboard == null) {
            toast("Nessun elemento selezionato");
            return;
        }
        if (!clipboard.exists()) {
            clipboard = null;
            toast("Elemento non piu' disponibile");
            return;
        }
        if (current == null) {
            return;
        }
        File destination = new File(current, clipboard.getName());
        if (destination.getAbsolutePath().equals(clipboard.getAbsolutePath())) {
            toast("Destinazione identica all'origine");
            return;
        }
        if (destination.exists()) {
            destination = uniqueFile(destination);
        }
        final File source = clipboard;
        final File target = destination;
        final boolean move = cut;
        clipboard = null;
        toast("Operazione in corso");
        io.execute(() -> {
            String failure = null;
            try {
                if (move) {
                    if (!source.renameTo(target)) {
                        copyRecursive(source, target);
                        if (!deleteRecursive(source)) {
                            throw new Exception("copia riuscita, eliminazione non riuscita");
                        }
                    }
                } else {
                    copyRecursive(source, target);
                }
            } catch (Exception e) {
                failure = e.getMessage();
            }
            final String error = failure;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                toast(error == null ? "Operazione completata" : "Errore: " + error);
                load(current);
            });
        });
    }

    private void showFileMenu(final File file) {
        final List<String> labels = new ArrayList<>();
        labels.add("Apri");
        labels.add("Rinomina");
        labels.add("Copia");
        labels.add("Sposta");
        labels.add("Elimina");
        if (!file.isDirectory()) {
            labels.add("Cifra (AES-256)");
            labels.add("Decifra (.enc)");
        }
        labels.add("Proprieta'");

        new AlertDialog.Builder(this)
                .setTitle(file.getName())
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    String choice = labels.get(which);
                    switch (choice) {
                        case "Apri":
                            if (file.isDirectory()) {
                                load(file);
                            } else {
                                openFile(file);
                            }
                            break;
                        case "Rinomina":
                            rename(file);
                            break;
                        case "Copia":
                            clipboard = file;
                            cut = false;
                            toast("Copiato negli appunti: " + file.getName());
                            break;
                        case "Sposta":
                            clipboard = file;
                            cut = true;
                            toast("Pronto a spostare: " + file.getName());
                            break;
                        case "Elimina":
                            confirmDelete(file);
                            break;
                        case "Cifra (AES-256)":
                            encryptFile(file);
                            break;
                        case "Decifra (.enc)":
                            decryptFile(file);
                            break;
                        case "Proprieta'":
                            showProperties(file);
                            break;
                        default:
                            break;
                    }
                })
                .show();
    }

    private void rename(final File file) {
        final EditText input = new EditText(this);
        input.setText(file.getName());
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setTextColor(Ui.TEXT);
        new AlertDialog.Builder(this)
                .setTitle("Rinomina")
                .setView(input)
                .setPositiveButton("SALVA", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast("Nome non valido");
                        return;
                    }
                    File parent = file.getParentFile();
                    File target = new File(parent == null ? current : parent, name);
                    if (target.exists()) {
                        toast("Nome gia' in uso");
                        return;
                    }
                    if (file.renameTo(target)) {
                        toast("Rinominato");
                        load(current);
                    } else {
                        toast("Impossibile rinominare");
                    }
                })
                .setNegativeButton("ANNULLA", null)
                .show();
    }

    private void confirmDelete(final File file) {
        new AlertDialog.Builder(this)
                .setTitle("Eliminare " + file.getName() + "?")
                .setMessage(file.isDirectory()
                        ? "La cartella e tutti i suoi contenuti verranno rimossi."
                        : "Il file verra' rimosso definitivamente.")
                .setPositiveButton("ELIMINA", (dialog, which) -> deleteInBackground(file))
                .setNegativeButton("ANNULLA", null)
                .show();
    }

    private void deleteInBackground(final File file) {
        toast("Eliminazione in corso");
        io.execute(() -> {
            final boolean deleted = deleteRecursive(file);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                toast(deleted ? "Eliminato" : "Eliminazione non riuscita");
                load(current);
            });
        });
    }

    private void encryptFile(final File file) {
        new AlertDialog.Builder(this)
                .setTitle("Cifrare il file?")
                .setMessage("Viene creato un file .enc con AES-256-GCM. L'originale viene eliminato al termine.")
                .setPositiveButton("CIFRA", (dialog, which) -> {
                    toast("Cifratura in corso");
                    io.execute(() -> {
                        try {
                            File output = new File(file.getAbsolutePath() + ".enc");
                            Crypto.encryptFile(file, output);
                            file.delete();
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) {
                                    return;
                                }
                                toast("File cifrato: " + output.getName());
                                load(current);
                            });
                        } catch (final Exception e) {
                            runOnUiThread(() -> {
                                if (!isFinishing() && !isDestroyed()) {
                                    toast("Errore: " + e.getMessage());
                                }
                            });
                        }
                    });
                })
                .setNegativeButton("ANNULLA", null)
                .show();
    }

    private void decryptFile(final File file) {
        if (!file.getName().endsWith(".enc")) {
            toast("Seleziona un file .enc");
            return;
        }
        toast("Decifratura in corso");
        io.execute(() -> {
            try {
                File output = new File(file.getParentFile(),
                        file.getName().substring(0, file.getName().length() - 4));
                if (output.exists()) {
                    output = uniqueFile(output);
                }
                Crypto.decryptFile(file, output);
                final File result = output;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    toast("File decifrato: " + result.getName());
                    load(current);
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        toast("Errore: " + e.getMessage());
                    }
                });
            }
        });
    }

    private void showProperties(File file) {
        StringBuilder text = new StringBuilder();
        text.append("Percorso: ").append(file.getAbsolutePath()).append('\n');
        if (!file.isDirectory()) {
            text.append("Dimensione: ").append(formatSize(file.length())).append('\n');
        }
        text.append("Modificato: ").append(dateFormat.format(new Date(file.lastModified()))).append('\n');
        text.append("Leggibile: ").append(file.canRead() ? "si" : "no").append('\n');
        text.append("Scrivibile: ").append(file.canWrite() ? "si" : "no");
        new AlertDialog.Builder(this)
                .setTitle(file.getName())
                .setMessage(text.toString())
                .setPositiveButton("CHIUDI", null)
                .show();
    }

    // ----------------------------------------------------------- Apertura

    private void openFile(File file) {
        String name = file.getName().toLowerCase(Locale.ITALIAN);
        if (name.endsWith(".apk")) {
            installApk(file);
            return;
        }
        if (name.endsWith(".enc")) {
            toast("File cifrato: usa Decifra dal menu contestuale");
            return;
        }
        String mime = null;
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1));
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(FileShareProvider.uriFor(this, file), mime == null ? "*/*" : mime);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            toast("Nessuna applicazione per questo formato");
        } catch (Exception e) {
            toast("Impossibile aprire il file");
        }
    }

    private void installApk(File file) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(FileShareProvider.uriFor(this, file),
                "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (Exception e) {
            toast("Installazione non disponibile");
        }
    }

    // ------------------------------------------------------------ Utility

    private static boolean deleteRecursive(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!deleteRecursive(child)) {
                        return false;
                    }
                }
            }
        }
        return file.delete();
    }

    private static void copyRecursive(File source, File destination) throws Exception {
        if (source.isDirectory()) {
            if (!destination.exists() && !destination.mkdirs()) {
                throw new Exception("Impossibile creare " + destination.getName());
            }
            File[] children = source.listFiles();
            if (children != null) {
                for (File child : children) {
                    copyRecursive(child, new File(destination, child.getName()));
                }
            }
            return;
        }
        try (FileInputStream in = new FileInputStream(source);
             FileOutputStream out = new FileOutputStream(destination)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        }
    }

    private File uniqueFile(File file) {
        String name = file.getName();
        File parent = file.getParentFile();
        String base = name;
        String extension = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            extension = name.substring(dot);
        }
        for (int i = 1; i < 999; i++) {
            File candidate = new File(parent, base + " (" + i + ")" + extension);
            if (!candidate.exists()) {
                return candidate;
            }
        }
        return file;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.ITALIAN, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.ITALIAN, "%.1f MB", mb);
        }
        return String.format(Locale.ITALIAN, "%.2f GB", mb / 1024.0);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private final class FileAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return entries.size();
        }

        @Override
        public File getItem(int position) {
            return entries.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            FileHolder holder;
            if (view == null) {
                view = getLayoutInflater().inflate(R.layout.item_file, parent, false);
                holder = new FileHolder();
                holder.icon = view.findViewById(R.id.f_icon);
                holder.name = view.findViewById(R.id.f_name);
                holder.meta = view.findViewById(R.id.f_meta);
                view.setTag(holder);
            } else {
                holder = (FileHolder) view.getTag();
            }
            File file = entries.get(position);

            holder.name.setText(file.getName());
            if (file.isDirectory()) {
                holder.icon.setImageResource(android.R.drawable.ic_menu_manage);
                holder.meta.setText("Cartella");
            } else {
                holder.icon.setImageResource(android.R.drawable.ic_menu_save);
                holder.meta.setText(formatSize(file.length()) + " · "
                        + dateFormat.format(new Date(file.lastModified())));
            }
            return view;
        }
    }

    private static final class FileHolder {
        ImageView icon;
        TextView name;
        TextView meta;
    }
}
