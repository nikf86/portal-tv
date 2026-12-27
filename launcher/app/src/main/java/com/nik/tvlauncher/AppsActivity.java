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
    private Set<String> hidden;
    private Grid adapter;

    static class App { String pkg, label; Drawable icon; }

    private int dp(float v) { return Math.round(v * d); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        hidden = new HashSet<>(Prefs.get(this).getStringSet(Prefs.K_HIDDEN, new HashSet<String>()));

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
        sub.setText("Πατήστε για εμφάνιση/απόκρυψη. Οι επιλεγμένες εμφανίζονται στην αρχική.");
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
        grid.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        adapter = new Grid();
        grid.setAdapter(adapter);
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Map<String, App> map = new LinkedHashMap<>();
        collect(pm, map, Intent.CATEGORY_LEANBACK_LAUNCHER);
        collect(pm, map, Intent.CATEGORY_LAUNCHER);
        apps.clear(); apps.addAll(map.values());
        Collections.sort(apps, new Comparator<App>() {
            public int compare(App a, App b) { return a.label.compareToIgnoreCase(b.label); }
        });
    }

    private void collect(PackageManager pm, Map<String, App> map, String category) {
        Intent it = new Intent(Intent.ACTION_MAIN); it.addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(it, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || map.containsKey(pkg)) continue;
            if (pm.getLaunchIntentForPackage(pkg) == null) continue;
            App a = new App(); a.pkg = pkg; a.label = ri.loadLabel(pm).toString();
            try { a.icon = ri.loadIcon(pm); } catch (Exception e) {}
            map.put(pkg, a);
        }
    }

    private void toggle(String pkg) {
        if (hidden.contains(pkg)) hidden.remove(pkg); else hidden.add(pkg);
        Prefs.get(this).edit().putStringSet(Prefs.K_HIDDEN, new HashSet<>(hidden)).apply();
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
            cell.setBackgroundResource(R.drawable.app_tile_bg);
            cell.setPadding(dp(12), dp(10), dp(12), dp(10));
            cell.setFocusable(true); cell.setClickable(true);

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
            boolean shown = !hidden.contains(a.pkg);
            mark.setText(shown ? "✓" : "＋");
            mark.setTextColor(Color.parseColor(shown ? "#57C98A" : "#8C97A6"));
            mark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            cell.addView(mark);

            cell.setOnClickListener(v -> toggle(a.pkg));
            return cell;
        }
    }
}
