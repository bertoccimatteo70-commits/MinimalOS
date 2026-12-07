package com.minimalos.shell;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Drawer simmetrico + Finder istantaneo su lista in memoria. */
public class DrawerActivity extends Activity {

    private Prefs prefs;
    private AppRepository repository;

    private GridView grid;
    private EditText search;
    private TextView countView;
    private TextView emptyView;
    private AppAdapter adapter;

    private List<AppEntry> all = new ArrayList<>();
    private List<AppEntry> shown = new ArrayList<>();
    private String lastQuery = "";
    private String lastAutoOpened = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_drawer);
        Ui.systemBars(this);

        prefs = Prefs.get(this);
        repository = AppRepository.get(this);
        repository.reload();

        grid = findViewById(R.id.grid);
        search = findViewById(R.id.search);
        countView = findViewById(R.id.count);
        emptyView = findViewById(R.id.empty);
        ImageButton settings = findViewById(R.id.btn_settings);

        grid.setNumColumns(prefs.gridColumns());
        adapter = new AppAdapter(this);
        grid.setAdapter(adapter);

        all = new ArrayList<>(repository.apps());
        shown = new ArrayList<>(all);
        adapter.setItems(shown);
        updateCounters();

        List<String> packages = new ArrayList<>();
        for (AppEntry entry : all) {
            packages.add(entry.pkg);
        }
        IconLoader.get(this).preload(packages);

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                filter(s == null ? "" : s.toString());
            }
        });

        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < shown.size()) {
                launch(shown.get(position));
            }
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < shown.size()) {
                showContextMenu(shown.get(position), view);
            }
            return true;
        });

        settings.setOnClickListener(v -> PinGate.gate(this, () -> {
            startActivity(new Intent(this, SettingsActivity.class));
            overridePendingTransition(0, 0);
        }));

        Ui.animateIn(this, findViewById(R.id.root));
        search.requestFocus();
        search.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 80);
    }

    @Override
    public void onBackPressed() {
        finish();
        overridePendingTransition(0, 0);
    }

    private void filter(String rawQuery) {
        String query = rawQuery.trim().toLowerCase(Locale.ITALIAN);
        if (!query.equals(lastQuery)) {
            lastQuery = query;
            lastAutoOpened = "";
        }
        if (query.isEmpty()) {
            shown = new ArrayList<>(all);
        } else {
            List<AppEntry> result = new ArrayList<>();
            for (AppEntry entry : all) {
                if (entry.searchKey.contains(query)) {
                    result.add(entry);
                }
            }
            shown = result;
        }
        adapter.setItems(shown);
        updateCounters();
        if (!query.isEmpty() && shown.size() == 1) {
            AppEntry only = shown.get(0);
            if (!only.pkg.equals(lastAutoOpened)) {
                lastAutoOpened = only.pkg;
                launch(only);
            }
        }
    }

    private void updateCounters() {
        countView.setText(String.format(Locale.ITALIAN, "%d applicazioni", shown.size()));
        emptyView.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        grid.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void launch(AppEntry entry) {
        Intent intent = repository.launchIntent(entry.pkg);
        if (intent == null) {
            toast("Applicazione non disponibile");
            return;
        }
        try {
            startActivity(intent);
            finish();
            overridePendingTransition(0, 0);
        } catch (Exception e) {
            toast("Impossibile avviare l'applicazione");
        }
    }

    private void showContextMenu(final AppEntry entry, View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        boolean inDock = prefs.dock().contains(entry.pkg);
        menu.getMenu().add(0, 1, 0, inDock ? "Rimuovi da Home" : "Aggiungi a Home");
        menu.getMenu().add(0, 2, 1, "Info app");
        menu.getMenu().add(0, 3, 2, "Disinstalla");
        menu.setOnMenuItemClickListener((MenuItem item) -> {
            switch (item.getItemId()) {
                case 1:
                    if (inDock) {
                        AppRepository.removeFromDock(prefs, entry.pkg);
                        toast("Rimosso dalla Home");
                    } else if (AppRepository.addToDock(prefs, entry.pkg)) {
                        toast("Aggiunto alla Home");
                    } else {
                        toast("Dock pieno (4 slot)");
                    }
                    return true;
                case 2:
                    Ui.openAppInfo(DrawerActivity.this, entry.pkg);
                    return true;
                case 3:
                    Ui.uninstall(DrawerActivity.this, entry.pkg);
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
