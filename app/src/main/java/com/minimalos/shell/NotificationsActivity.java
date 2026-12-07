package com.minimalos.shell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Pannello notifiche minimale, alimentato dal NotificationListenerService. */
public class NotificationsActivity extends Activity {

    private final NotifStore.Listener storeListener = () -> runOnUiThread(this::refresh);
    private final SimpleDateFormat hourFormat = new SimpleDateFormat("HH:mm", Locale.ITALIAN);

    private ListView list;
    private TextView empty;
    private TextView hint;
    private NotifAdapter adapter;

    private float downX;
    private float downY;
    private int downPosition = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notifications);
        Ui.systemBars(this);

        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        hint = findViewById(R.id.hint);

        adapter = new NotifAdapter();
        list.setAdapter(adapter);

        list.setOnItemClickListener((parent, view, position, id) -> open(adapter.getItem(position)));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            NotifStore.Item item = adapter.getItem(position);
            askSilence(item);
            return true;
        });
        list.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    downPosition = list.pointToPosition((int) event.getX(), (int) event.getY());
                    return false;
                case MotionEvent.ACTION_UP:
                    float dx = event.getRawX() - downX;
                    float dy = event.getRawY() - downY;
                    if (downPosition >= 0
                            && Math.abs(dx) > Ui.dp(this, 110)
                            && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        dismiss(downPosition, dx > 0 ? 1 : -1);
                    }
                    downPosition = -1;
                    return false;
                default:
                    return false;
            }
        });

        TextView clearAll = findViewById(R.id.clear_all);
        clearAll.setOnClickListener(v -> clearAll());

        hint.setOnClickListener(v -> {
            if (!NotifBridge.available()) {
                toast("Edizione standard: le notifiche richiedono MinimalOS-full.apk");
            } else if (!listenerEnabled()) {
                openListenerSettings();
            }
        });

        Ui.animateIn(this, findViewById(R.id.root));
    }

    @Override
    protected void onResume() {
        super.onResume();
        NotifStore.addListener(storeListener);
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        NotifStore.removeListener(storeListener);
    }

    private void refresh() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        List<NotifStore.Item> items = NotifStore.snapshot();
        adapter.setItems(items);
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        list.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        if (!NotifBridge.available()) {
            hint.setText("Edizione standard senza accesso notifiche");
        } else if (listenerEnabled()) {
            hint.setText("Tocca per aprire · scorri per chiudere · tieni premuto per silenziare");
        } else {
            hint.setText("Servizio notifiche non attivo · tocca per abilitarlo");
        }
    }

    private boolean listenerEnabled() {
        if (!NotifBridge.available()) {
            return false;
        }
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(getPackageName());
    }

    private void openListenerSettings() {
        if (!NotifBridge.available()) {
            toast("Edizione standard: le notifiche richiedono MinimalOS-full.apk");
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            toast("Impostazioni notifiche non disponibili");
        }
    }

    private void open(NotifStore.Item item) {
        if (item == null) {
            return;
        }
        try {
            if (item.pendingIntent != null) {
                item.pendingIntent.send();
            }
        } catch (Exception e) {
            toast("Impossibile aprire la notifica");
        }
        finish();
        overridePendingTransition(0, 0);
    }

    private void dismiss(int position, int direction) {
        if (position < 0 || position >= adapter.getCount()) {
            return;
        }
        final NotifStore.Item item = adapter.getItem(position);
        int childIndex = position - list.getFirstVisiblePosition();
        View child = list.getChildAt(childIndex);
        Runnable end = () -> {
            cancelKey(item.key);
            NotifStore.remove(item.key);
        };
        if (child != null) {
            child.animate()
                    .translationX(direction * child.getWidth())
                    .alpha(0f)
                    .setDuration(Ui.ANIM_MS)
                    .withEndAction(end)
                    .start();
        } else {
            end.run();
        }
    }

    private void askSilence(final NotifStore.Item item) {
        if (item == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Silenziare " + item.app + "?")
                .setMessage("Le notifiche di questo pacchetto non compariranno piu' nel pannello.")
                .setPositiveButton("SILENZIA", (dialog, which) -> {
                    Prefs.get(this).silence(item.pkg, true);
                    List<NotifStore.Item> snapshot = NotifStore.snapshot();
                    for (NotifStore.Item entry : snapshot) {
                        if (entry.pkg.equals(item.pkg)) {
                            cancelKey(entry.key);
                        }
                    }
                    NotifStore.removePackage(item.pkg);
                    toast("Pacchetto silenziato");
                })
                .setNegativeButton("ANNULLA", null)
                .show();
    }

    private void clearAll() {
        NotifBridge.cancelAll();
        NotifStore.clear();
    }

    private void cancelKey(String key) {
        NotifBridge.cancel(key);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private final class NotifAdapter extends BaseAdapter {

        private List<NotifStore.Item> items = new ArrayList<>();

        void setItems(List<NotifStore.Item> newItems) {
            items = newItems;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public NotifStore.Item getItem(int position) {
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
                view = getLayoutInflater().inflate(R.layout.item_notification, parent, false);
            }
            NotifStore.Item item = items.get(position);
            TextView app = view.findViewById(R.id.n_app);
            TextView time = view.findViewById(R.id.n_time);
            TextView title = view.findViewById(R.id.n_title);
            TextView text = view.findViewById(R.id.n_text);

            app.setText(item.app);
            time.setText(hourFormat.format(new Date(item.time)));
            title.setText(item.title);
            text.setText(item.text);
            text.setVisibility(item.text.isEmpty() ? View.GONE : View.VISIBLE);
            return view;
        }
    }
}
