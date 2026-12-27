package com.nik.tvlauncher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {

    static class AppItem {
        String label;
        String pkg;
        Drawable icon;
    }

    private final List<AppItem> allApps = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private Set<String> hidden = new HashSet<>();
    private boolean editMode = false;
    private boolean firstRun = true;

    private GridView grid;
    private AppAdapter adapter;
    private TextView clock;
    private TextView hint;
    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("tvl", MODE_PRIVATE);
        hidden = new HashSet<>(prefs.getStringSet("hidden", new HashSet<String>()));
        firstRun = prefs.getBoolean("firstRun", true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(40), dp(28), dp(40), dp(24));

        // ---- top bar ----
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        clock = new TextView(this);
        clock.setTextColor(0xFFF1F3F4);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(clock, clp);

        bar.addView(iconButton("audio", R.drawable.ic_audio));
        bar.addView(iconButton("network", R.drawable.ic_network));
        bar.addView(iconButton("tailscale", R.drawable.ic_tailscale));
        bar.addView(iconButton("settings", R.drawable.ic_settings));

        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- hint line ----
        hint = new TextView(this);
        hint.setTextColor(0x99F1F3F4);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setPadding(0, dp(10), 0, 0);
        root.addView(hint, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- app grid ----
        grid = new GridView(this);
        grid.setColumnWidth(dp(172));
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(14));
        grid.setVerticalSpacing(dp(14));
        grid.setPadding(0, dp(18), 0, dp(18));
        grid.setClipToPadding(false);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        // Click/long-press are handled per-tile in getView (focusable child views
        // don't deliver events to AdapterView item listeners).
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        loadApps();
        rebuild();
        updateHint();
        tickClock();
        grid.requestFocus();
    }

    private ImageButton iconButton(final String action, int res) {
        ImageButton ib = new ImageButton(this);
        ib.setImageResource(res);
        ib.setBackgroundResource(R.drawable.icon_bg);
        ib.setColorFilter(0xFFEDEFF2);
        ib.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int s = dp(46);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.leftMargin = dp(12);
        ib.setLayoutParams(lp);
        ib.setPadding(dp(11), dp(11), dp(11), dp(11));
        ib.setFocusable(true);
        ib.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doAction(action);
            }
        });
        return ib;
    }

    private void doAction(String a) {
        try {
            if (a.equals("audio")) {
                Intent i = new Intent();
                i.setClassName("com.android.systemui", "com.android.systemui.tv.media.TvMediaOutputDialogActivity");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } else if (a.equals("settings")) {
                startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (a.equals("network")) {
                try {
                    startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
            } else if (a.equals("tailscale")) {
                Intent li = getPackageManager().getLaunchIntentForPackage("com.tailscale.ipn");
                if (li != null) {
                    li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(li);
                } else {
                    toast("Tailscale app not found");
                }
            }
        } catch (Exception e) {
            toast("Can't open " + a);
        }
    }

    private void launchApp(String pkg) {
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } else {
            toast("Can't launch this app");
        }
    }

    private void loadApps() {
        allApps.clear();
        PackageManager pm = getPackageManager();
        Set<String> seen = new HashSet<>();

        Intent lb = new Intent(Intent.ACTION_MAIN);
        lb.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        addResolved(pm, pm.queryIntentActivities(lb, 0), seen);

        Intent mn = new Intent(Intent.ACTION_MAIN);
        mn.addCategory(Intent.CATEGORY_LAUNCHER);
        addResolved(pm, pm.queryIntentActivities(mn, 0), seen);

        Collections.sort(allApps, new Comparator<AppItem>() {
            @Override
            public int compare(AppItem a, AppItem b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
    }

    private void addResolved(PackageManager pm, List<ResolveInfo> ris, Set<String> seen) {
        String self = getPackageName();
        for (ResolveInfo ri : ris) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(self)) continue;
            if (seen.contains(pkg)) continue;
            seen.add(pkg);
            AppItem it = new AppItem();
            it.pkg = pkg;
            it.label = ri.loadLabel(pm).toString();
            Drawable d = null;
            try {
                d = ri.activityInfo.loadBanner(pm);
            } catch (Exception ignore) {
            }
            if (d == null) d = ri.loadIcon(pm);
            it.icon = d;
            allApps.add(it);
        }
    }

    private void rebuild() {
        shown.clear();
        for (AppItem it : allApps) {
            boolean h = hidden.contains(it.pkg);
            if (editMode || !h) shown.add(it);
        }
        adapter.notifyDataSetChanged();
    }

    private void toggleHidden(AppItem it) {
        if (hidden.contains(it.pkg)) {
            hidden.remove(it.pkg);
            toast(it.label + " shown");
        } else {
            hidden.add(it.pkg);
            toast(it.label + " hidden");
        }
        prefs.edit().putStringSet("hidden", new HashSet<>(hidden)).apply();
        rebuild();
    }

    private void updateHint() {
        if (editMode) {
            hint.setText("Edit mode  \u2022  OK or long-press toggles an app  \u2022  hidden apps are dimmed  \u2022  press MENU to finish");
        } else if (firstRun) {
            hint.setText("Tip: long-press an app to hide it  \u2022  press MENU to manage hidden apps");
        } else {
            hint.setText("");
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            editMode = !editMode;
            if (firstRun) {
                firstRun = false;
                prefs.edit().putBoolean("firstRun", false).apply();
            }
            updateHint();
            rebuild();
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    @Override
    public void onBackPressed() {
        if (editMode) {
            editMode = false;
            updateHint();
            rebuild();
        }
        // otherwise stay on the home screen
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void tickClock() {
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM  HH:mm", Locale.getDefault());
        clock.setText(f.format(new Date()));
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                tickClock();
            }
        }, 20000);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int i) {
            return shown.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            LinearLayout cell;
            ImageView iv;
            TextView tv;
            if (cv instanceof LinearLayout) {
                cell = (LinearLayout) cv;
                iv = (ImageView) cell.findViewById(1001);
                tv = (TextView) cell.findViewById(1002);
            } else {
                cell = new LinearLayout(MainActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(dp(12), dp(12), dp(12), dp(12));
                cell.setBackgroundResource(R.drawable.tile_bg);
                cell.setFocusable(true);
                cell.setFocusableInTouchMode(false);
                cell.setClickable(true);
                cell.setLongClickable(true);
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        AppItem t = (AppItem) v.getTag();
                        if (t == null) return;
                        if (editMode) { toggleHidden(t); } else { launchApp(t.pkg); }
                    }
                });
                cell.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        AppItem t = (AppItem) v.getTag();
                        if (t != null) toggleHidden(t);
                        return true;
                    }
                });

                iv = new ImageView(MainActivity.this);
                iv.setId(1001);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(148), dp(84));
                iv.setLayoutParams(ip);
                cell.addView(iv);

                tv = new TextView(MainActivity.this);
                tv.setId(1002);
                tv.setTextColor(0xFFEDEFF2);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                tv.setGravity(Gravity.CENTER);
                tv.setMaxLines(1);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(148), ViewGroup.LayoutParams.WRAP_CONTENT);
                tp.topMargin = dp(8);
                tv.setLayoutParams(tp);
                cell.addView(tv);
            }
            AppItem it = shown.get(pos);
            cell.setTag(it);
            iv.setImageDrawable(it.icon);
            tv.setText(it.label);
            cell.setAlpha((editMode && hidden.contains(it.pkg)) ? 0.35f : 1f);
            return cell;
        }
    }
}
