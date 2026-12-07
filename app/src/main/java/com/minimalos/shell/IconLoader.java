package com.minimalos.shell;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Cache LruCache di icone native (AdaptiveIconDrawable / Drawable reali).
 * Il caricamento avviene su un pool dedicato a priorita' bassa; il tetto di
 * memoria e' configurabile tra 10 MB e 40 MB.
 */
public final class IconLoader {

    public interface Callback {
        void onLoaded(Bitmap bitmap);
    }

    private static volatile IconLoader instance;

    private final Context app;
    private final PackageManager pm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool;
    private final Map<String, List<Callback>> waiting = new HashMap<>();

    private LruCache<String, Bitmap> cache;
    private int budgetMb;
    private volatile int iconPx;

    private IconLoader(Context context) {
        app = context.getApplicationContext();
        pm = app.getPackageManager();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "minimalos-icons");
            thread.setPriority(Thread.MIN_PRIORITY);
            thread.setDaemon(true);
            return thread;
        };
        // Pool senza thread permanenti: i worker terminano dopo 20 s di inattivita'.
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                0, 2, 20L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), factory);
        executor.allowCoreThreadTimeOut(true);
        pool = executor;
        budgetMb = Prefs.get(app).cacheMb();
        cache = newCache(budgetMb);
        iconPx = computePx();
    }

    public static IconLoader get(Context context) {
        IconLoader local = instance;
        if (local == null) {
            synchronized (IconLoader.class) {
                local = instance;
                if (local == null) {
                    local = new IconLoader(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    private LruCache<String, Bitmap> newCache(int mb) {
        return new LruCache<String, Bitmap>(mb * 1024) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
    }

    /**
     * Applica tetto cache e dimensione icone correnti. Se cambia la dimensione,
     * le bitmap gia' in cache non sono piu' valide e vengono scartate.
     */
    public synchronized void applyBudget(int mb) {
        int newPx = computePx();
        if (mb == budgetMb && newPx == iconPx) {
            return;
        }
        budgetMb = mb;
        iconPx = newPx;
        cache = newCache(mb);
    }

    /** Lato in pixel delle icone in cache, usato dagli adapter. */
    public int iconPx() {
        return iconPx;
    }

    private int computePx() {
        float density = app.getResources().getDisplayMetrics().density;
        int px = Math.round(Prefs.get(app).iconDp() * density);
        return Math.max(48, Math.min(192, px));
    }

    public synchronized Bitmap peek(String pkg) {
        return cache.get(pkg);
    }

    public void load(final String pkg, final Callback callback) {
        if (pkg == null) {
            callback.onLoaded(null);
            return;
        }
        final Bitmap cached = peek(pkg);
        if (cached != null) {
            callback.onLoaded(cached);
            return;
        }
        boolean startWorker = false;
        synchronized (waiting) {
            List<Callback> callbacks = waiting.get(pkg);
            if (callbacks == null) {
                callbacks = new ArrayList<>(2);
                waiting.put(pkg, callbacks);
                startWorker = true;
            }
            callbacks.add(callback);
        }
        if (!startWorker) {
            return;
        }
        pool.execute(() -> {
            final Bitmap bitmap = render(pkg);
            if (bitmap != null) {
                synchronized (IconLoader.this) {
                    cache.put(pkg, bitmap);
                }
            }
            List<Callback> callbacks;
            synchronized (waiting) {
                callbacks = waiting.remove(pkg);
            }
            if (callbacks != null) {
                main.post(() -> {
                    for (Callback cb : callbacks) {
                        cb.onLoaded(bitmap);
                    }
                });
            }
        });
    }

    /** Pre-carica in background un intero elenco di pacchetti. */
    public void preload(List<String> packages) {
        for (String pkg : packages) {
            if (pkg == null || pkg.isEmpty() || peek(pkg) != null) {
                continue;
            }
            load(pkg, bitmap -> {
                // preload silenzioso
            });
        }
    }

    private Bitmap render(String pkg) {
        try {
            Drawable drawable = pm.getApplicationIcon(pkg);
            return toBitmap(drawable, iconPx);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap toBitmap(Drawable drawable, int size) {
        if (drawable == null) {
            return null;
        }
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (drawable instanceof BitmapDrawable) {
            Bitmap source = ((BitmapDrawable) drawable).getBitmap();
            if (source != null) {
                // Riscala subito: conservare la bitmap originale dell'app nella
                // cache significherebbe tenere icone molto piu' grandi del necessario.
                canvas.drawBitmap(source, null, new Rect(0, 0, size, size),
                        new Paint(Paint.FILTER_BITMAP_FLAG));
                return bitmap;
            }
        }
        drawable.setBounds(0, 0, size, size);
        drawable.draw(canvas);
        return bitmap;
    }

    public synchronized void evictAll() {
        cache.evictAll();
    }

    /** MB attualmente occupati dalla cache icone. */
    public synchronized int usedMb() {
        return cache.size() / 1024;
    }
}
