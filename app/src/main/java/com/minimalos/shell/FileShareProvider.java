package com.minimalos.shell;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Locale;

/**
 * Provider minimale per aprire file con le app di sistema e installare APK.
 * Sostituisce androidx FileProvider: solo API native.
 */
public class FileShareProvider extends ContentProvider {

    public static Uri uriFor(Context context, File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(context.getPackageName() + ".files")
                .appendPath(file.getAbsolutePath())
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    /** Nome e dimensione reali: molte app li leggono prima di aprire lo stream. */
    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file = resolve(uri);
        if (file == null) {
            return null;
        }
        String[] columns = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) {
                row.add(file.getName());
            } else if (OpenableColumns.SIZE.equals(column)) {
                row.add(file.isDirectory() ? 0 : file.length());
            } else {
                row.add(null);
            }
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        File file = resolve(uri);
        if (file == null || file.isDirectory()) {
            return "application/octet-stream";
        }
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String mime = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
            if (mime != null) {
                return mime;
            }
        }
        return "application/octet-stream";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolve(uri);
        if (file == null) {
            throw new FileNotFoundException("Percorso non disponibile");
        }
        int flags = ParcelFileDescriptor.MODE_READ_ONLY;
        if (mode != null && mode.contains("w")) {
            flags = ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE;
        }
        return ParcelFileDescriptor.open(file, flags);
    }

    /** File canonico, esistente e dentro un'area consentita, oppure null. */
    private File resolve(Uri uri) {
        String path = uri.getPath();
        if (path == null || path.isEmpty()) {
            return null;
        }
        File file;
        try {
            file = new File(path).getCanonicalFile();
        } catch (Exception e) {
            return null;
        }
        if (!file.exists() || !isAllowed(file)) {
            return null;
        }
        return file;
    }

    private boolean isAllowed(File file) {
        String path = file.getAbsolutePath();
        // Volumi esterni (inclusa la scheda SD) e area privata dell'app.
        if (path.startsWith("/storage/") || path.startsWith("/mnt/media_rw/")) {
            return true;
        }
        Context context = getContext();
        if (context == null) {
            return false;
        }
        if (path.startsWith(context.getFilesDir().getAbsolutePath())
                || path.startsWith(context.getCacheDir().getAbsolutePath())) {
            return true;
        }
        File[] dirs = context.getExternalFilesDirs(null);
        if (dirs != null) {
            for (File dir : dirs) {
                if (dir != null && (path.startsWith(dir.getAbsolutePath() + "/")
                        || path.equals(dir.getAbsolutePath()))) {
                    return true;
                }
            }
        }
        return false;
    }
}
