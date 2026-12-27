package com.nik.tvlauncher;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pick which apps appear in the launcher's main rail (tap to toggle). */
public class AppsActivity extends Activity {

    private float d;
    private final List<App> apps = new ArrayList<>();
    private Set<String> shown;
    private Grid adapter;

    static class App { String pkg, label; Drawable icon; }

    private int dp(float v) { return Math.round(v * d); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        shown = Prefs.shown(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0A0E14"));
        root.setPadding(dp(32), dp(26), dp(32), dp(20));

        TextView h = new TextView(this);
        h.setText("Εφαρμογές στο μενού");
        h.setTextColor(Color.parseColor("#ECEFF3"));
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(h);

        TextView sub = new TextView(this);
        sub.setText("Πατήστε για προσθήκη/αφαίρεση. Οι επιλεγμένες (✓) εμφανίζονται στην αρχική.");
        sub.setTextColor(Color.parseColor("#8C97A6"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, dp(4), 0, dp(14));
        root.addView(sub);

        loadApps();

        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(150));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(dp(10));
        grid.setHorizontalSpacing(dp(10));
        grid.setFocusable(true);
        grid.setChoiceMode(GridView.CHOICE_MODE_NONE);
        grid.setSelector(R.drawable.app_tile_bg);
        grid.setDrawSelectorOnTop(false);
        adapter = new Grid();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, pos, id) -> toggle(apps.get(pos).pkg));
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private void loadApps() {
        apps.clear();
        for (MainActivity.AppItem it : MainActivity.allLaunchable(getPackageManager(), getPackageName())) {
            App a = new App(); a.pkg = it.pkg; a.label = it.label; a.icon = it.icon;
            apps.add(a);
        }
    }

    private void toggle(String pkg) {
        if (shown.contains(pkg)) shown.remove(pkg); else shown.add(pkg);
        Prefs.saveShown(this, shown);
        adapter.notifyDataSetChanged();
    }

    private class Grid extends BaseAdapter {
        public int getCount() { return apps.size(); }
        public Object getItem(int i) { return apps.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int pos, View cv, ViewGroup parent) {
            final App a = apps.get(pos);
            LinearLayout cell = new LinearLayout(AppsActivity.this);
            cell.setOrientation(LinearLayout.HORIZONTAL);
            cell.setGravity(Gravity.CENTER_VERTICAL);
            cell.setPadding(dp(12), dp(10), dp(12), dp(10));
            cell.setFocusable(false); cell.setClickable(false);

            ImageView icon = new ImageView(AppsActivity.this);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (a.icon != null) icon.setImageDrawable(a.icon); else icon.setImageResource(R.drawable.ic_launcher);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(40), dp(40));
            il.rightMargin = dp(12);
            cell.addView(icon, il);

            TextView name = new TextView(AppsActivity.this);
            name.setText(a.label);
            name.setTextColor(Color.parseColor("#ECEFF3"));
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView mark = new TextView(AppsActivity.this);
            boolean isOn = shown.contains(a.pkg);
            mark.setText(isOn ? "✓" : "＋");
            mark.setTextColor(Color.parseColor(isOn ? "#57C98A" : "#8C97A6"));
            mark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            cell.addView(mark);
            return cell;
        }
    }
}
