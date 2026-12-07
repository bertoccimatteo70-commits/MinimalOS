package com.minimalos.shell;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Elenco completo delle app installate: deseleziona per nascondere dal Drawer. */
public class BloatwareActivity extends Activity {

    private Prefs prefs;
    private Set<String> hidden;
    private List<AppEntry> all = new ArrayList<>();
    private List<AppEntry> shown = new ArrayList<>();

    private CheckedAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_bloatware);
        Ui.systemBars(this);

        prefs = Prefs.get(this);
        hidden = prefs.hidden();
        all = new ArrayList<>(AppRepository.get(this).allInstalled());
        shown = new ArrayList<>(all);

        TextView hint = findViewById(R.id.hint);
        hint.setText("Deseleziona un'app per nasconderla dal Drawer. Nessuna app viene disinstallata o modificata.");

        ListView list = findViewById(R.id.list);
        adapter = new CheckedAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            AppEntry entry = shown.get(position);
            if (hidden.contains(entry.pkg)) {
                hidden.remove(entry.pkg);
            } else {
                hidden.add(entry.pkg);
            }
            prefs.setHidden(hidden);
            AppRepository.get(this).reload();
            adapter.notifyDataSetChanged();
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Ui.openAppInfo(this, shown.get(position).pkg);
            return true;
        });

        EditText search = findViewById(R.id.search);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                filter(s == null ? "" : s.toString().trim().toLowerCase(Locale.ITALIAN));
            }
        });
    }

    private void filter(String query) {
        if (query.isEmpty()) {
            shown = new ArrayList<>(all);
        } else {
            List<AppEntry> result = new ArrayList<>();
            for (AppEntry entry : all) {
                if (entry.searchKey.contains(query) || entry.pkg.toLowerCase(Locale.ITALIAN).contains(query)) {
                    result.add(entry);
                }
            }
            shown = result;
        }
        adapter.notifyDataSetChanged();
    }

    private final class CheckedAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public AppEntry getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            CheckedTextView view;
            if (convertView instanceof CheckedTextView) {
                view = (CheckedTextView) convertView;
            } else {
                view = (CheckedTextView) getLayoutInflater()
                        .inflate(android.R.layout.simple_list_item_multiple_choice, parent, false);
            }
            AppEntry entry = shown.get(position);
            view.setText(entry.label + "\n" + entry.pkg);
            view.setTextSize(14f);
            view.setChecked(!hidden.contains(entry.pkg));
            return view;
        }
    }
}
