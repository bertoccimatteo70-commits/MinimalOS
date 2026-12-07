package com.minimalos.shell;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Adapter del Drawer: icona reale, nome reale, nessun filtro. */
public class AppAdapter extends BaseAdapter {

    private final Context context;
    private final LayoutInflater inflater;
    private final IconLoader icons;
    private final Prefs prefs;
    private final int density;

    private List<AppEntry> items = new ArrayList<>();

    public AppAdapter(Context context) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        this.icons = IconLoader.get(context);
        this.prefs = Prefs.get(context);
        int density = context.getResources().getDisplayMetrics().densityDpi / 160;
        this.density = density <= 0 ? 1 : density;
    }

    public void setItems(List<AppEntry> entries) {
        this.items = entries == null ? new ArrayList<>() : entries;
        notifyDataSetChanged();
    }

    public List<AppEntry> items() {
        return items;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public AppEntry getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView;
        Holder holder;
        if (view == null) {
            view = inflater.inflate(R.layout.item_app, parent, false);
            holder = new Holder();
            holder.icon = view.findViewById(R.id.icon);
            holder.label = view.findViewById(R.id.label);
            view.setTag(holder);
        } else {
            holder = (Holder) view.getTag();
        }

        final AppEntry entry = items.get(position);
        holder.label.setText(entry.label);
        holder.label.setTextSize(prefs.labelSp());

        int sizePx = Math.round(prefs.iconDp() * density);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) holder.icon.getLayoutParams();
        if (params.width != sizePx || params.height != sizePx) {
            params.width = sizePx;
            params.height = sizePx;
            holder.icon.setLayoutParams(params);
        }

        final ImageView target = holder.icon;
        target.setTag(entry.pkg);
        Bitmap cached = icons.peek(entry.pkg);
        if (cached != null) {
            target.setImageBitmap(cached);
        } else {
            target.setImageResource(android.R.drawable.sym_def_app_icon);
            final String pkg = entry.pkg;
            icons.load(pkg, bitmap -> {
                if (bitmap != null && pkg.equals(target.getTag())) {
                    target.setImageBitmap(bitmap);
                }
            });
        }
        return view;
    }

    private static final class Holder {
        ImageView icon;
        TextView label;
    }
}
