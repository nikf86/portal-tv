package com.nik.tvlauncher;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.ToneGenerator;
import android.os.SystemClock;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private float density;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();

    private TextView clockTv, dateTv;
    private ImageView wIcon;
    private TextView wTemp, wPlace, wCond, wWind, wRain, wGust;
    private LinearLayout forecastBox, roomRow;

    private ImageButton audioBtn, netBtn, tsBtn, sleepBtn, speedBtn;
    private LinearLayout sleepPill, speedPill;
    private TextView sleepPillText;
    private boolean speedRunning = false;
    private int sleepMin = 0;
    private long sleepEndElapsed = 0;
    private boolean sleepRunning = false;
    private static final int C_GREEN = Color.parseColor("#57C98A");
    private static final int C_RED = Color.parseColor("#E2574B");
    private static final int C_NEUTRAL = Color.parseColor("#D4DBE4");
    private final java.util.Locale EL = new java.util.Locale("el");

    private GridView grid;
    private AppAdapter adapter;
    private final List<AppItem> apps = new ArrayList<>();
    private Set<String> hidden = new HashSet<>();
    private boolean editMode = false;

    private int dp(float v) { return Math.round(v * density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        hidden = new HashSet<>(Prefs.get(this).getStringSet(Prefs.K_HIDDEN, new HashSet<String>()));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(34), dp(26), dp(34), dp(22));

        root.addView(buildTopBar());
        root.addView(buildWeatherCard());
        root.addView(buildRoomRow());
        root.addView(buildAppsHeader());

        grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(128));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(14));
        grid.setVerticalSpacing(dp(16));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        grid.setClipToPadding(false);
        grid.setPadding(0, dp(6), 0, dp(6));
        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        grid.setLayoutParams(glp);
        root.addView(grid);

        setContentView(root);

        loadApps();
        startClock();
        refreshWeather();
        refreshRooms();
        updateStatus();
        ui.postDelayed(weatherLoop, 30 * 60 * 1000L);
        ui.postDelayed(roomLoop, 60 * 1000L);
        ui.postDelayed(statusLoop, 12 * 1000L);
    }

    // ---------- top bar: clock + control icons ----------
    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockTv = text("", 40, "#EDF0F4", true);
        dateTv = text("", 15, "#8C97A4", false);
        clockBox.addView(clockTv);
        clockBox.addView(dateTv);
        bar.addView(clockBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout ctrls = new LinearLayout(this);
        ctrls.setOrientation(LinearLayout.HORIZONTAL);
        ctrls.setGravity(Gravity.CENTER_VERTICAL);
        ctrls.addView(buildSpeedPill());
        ctrls.addView(buildSleepPill());
        audioBtn = controlIcon(R.drawable.ic_audio, "audio");
        netBtn = controlIcon(R.drawable.ic_network, "network");
        tsBtn = controlIcon(R.drawable.ic_tailscale, "tailscale");
        speedBtn = controlIcon(R.drawable.ic_speed, "speed");
        sleepBtn = controlIcon(R.drawable.ic_sleep, "sleep");
        ctrls.addView(audioBtn);
        ctrls.addView(netBtn);
        ctrls.addView(tsBtn);
        ctrls.addView(speedBtn);
        ctrls.addView(sleepBtn);
        ctrls.addView(controlIcon(R.drawable.ic_settings, "settings"));
        bar.addView(ctrls);
        return bar;
    }

    private ImageButton controlIcon(int res, final String kind) {
        ImageButton ib = new ImageButton(this);
        ib.setImageResource(res);
        ib.setBackgroundResource(R.drawable.circle_bg);
        ib.setColorFilter(Color.parseColor("#D4DBE4"));
        ib.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int s = dp(44);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.leftMargin = dp(10);
        ib.setLayoutParams(lp);
        int p = dp(10);
        ib.setPadding(p, p, p, p);
        ib.setFocusable(true);
        ib.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doControl(kind); }
        });
        if (kind.equals("settings")) {
            ib.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    startActivity(new Intent(MainActivity.this, SetupActivity.class));
                    return true;
                }
            });
        }
        return ib;
    }

    private void doControl(String kind) {
        try {
            if (kind.equals("audio")) {
                Intent i = new Intent();
                i.setClassName("com.android.systemui",
                        "com.android.systemui.tv.media.TvMediaOutputDialogActivity");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } else if (kind.equals("network")) {
                startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
            } else if (kind.equals("tailscale")) {
                Intent i = getPackageManager().getLaunchIntentForPackage("com.tailscale.ipn");
                if (i != null) startActivity(i);
                else Toast.makeText(this, "Tailscale not installed", Toast.LENGTH_SHORT).show();
            } else if (kind.equals("sleep")) {
                cycleSleep();
            } else if (kind.equals("speed")) {
                runSpeedTest();
            } else if (kind.equals("settings")) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        } catch (Exception e) {
            Toast.makeText(this, "Can't open " + kind, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- weather card ----------
    private View buildWeatherCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackgroundResource(R.drawable.glass_card);
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        card.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(16);
        card.setLayoutParams(clp);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(wPlace = text("Χωραφάκια · Αεροδρόμιο Χανίων", 12, "#8C97A4", false));
        LinearLayout tl = new LinearLayout(this);
        tl.setOrientation(LinearLayout.HORIZONTAL);
        tl.setGravity(Gravity.CENTER_VERTICAL);
        wIcon = new ImageView(this);
        wIcon.setImageResource(R.drawable.ic_w_cloud);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(42), dp(42));
        il.rightMargin = dp(10);
        tl.addView(wIcon, il);
        tl.addView(wTemp = text("–°", 40, "#EDF0F4", true));
        left.addView(tl);
        left.addView(wCond = text("Φόρτωση…", 13, "#AEB6C1", false));
        card.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.VERTICAL);
        wWind = statRow(stats, R.drawable.ic_wind, "–");
        wRain = statRow(stats, R.drawable.ic_droplet, "–");
        wGust = statRow(stats, R.drawable.ic_gust, "–");
        card.addView(stats, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        forecastBox = new LinearLayout(this);
        forecastBox.setOrientation(LinearLayout.HORIZONTAL);
        forecastBox.setGravity(Gravity.END);
        card.addView(forecastBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        return card;
    }

    private TextView statRow(LinearLayout parent, int icon, String val) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(3));
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(18), dp(18));
        lp.rightMargin = dp(8);
        row.addView(iv, lp);
        TextView tv = text(val, 13, "#D6DCE4", false);
        row.addView(tv);
        parent.addView(row);
        return tv;
    }

    private void fillForecast(Weather w) {
        forecastBox.removeAllViews();
        for (int i = 0; i < 3; i++) {
            if (w.hLabel[i] == null || w.hLabel[i].isEmpty()) continue;
            forecastBox.addView(forecastCol(w.hLabel[i], iconFor(w.hCode[i]),
                    Math.round(w.hTemp[i]) + "°"));
        }
        forecastBox.addView(forecastCol(w.tmrLabel, iconFor(w.tmrCode),
                Math.round(w.tmrHi) + "°"));
    }

    private View forecastCol(String label, int icon, String temp) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(8), 0, dp(8), 0);
        col.addView(text(label, 10, "#8C97A4", false));
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(20), dp(20));
        lp.topMargin = dp(3); lp.bottomMargin = dp(3);
        col.addView(iv, lp);
        col.addView(text(temp, 12, "#D6DCE4", false));
        return col;
    }

    private int iconFor(int code) {
        if (code == 0 || code == 1) return R.drawable.ic_w_clear;
        if (code == 2) return R.drawable.ic_w_partly;
        if (code == 3) return R.drawable.ic_w_cloud;
        if (code == 45 || code == 48) return R.drawable.ic_w_fog;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return R.drawable.ic_w_snow;
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82) || (code >= 95)) return R.drawable.ic_w_rain;
        return R.drawable.ic_w_cloud;
    }

    // ---------- room row ----------
    private View buildRoomRow() {
        roomRow = new LinearLayout(this);
        roomRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        roomRow.setLayoutParams(lp);
        return roomRow;
    }

    private void showConnectTile() {
        roomRow.removeAllViews();
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackgroundResource(R.drawable.app_tile_bg);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(16), dp(16), dp(16), dp(16));
        tile.setFocusable(true);
        tile.addView(text("Connect Home Assistant", 15, "#EDF0F4", true));
        tile.addView(text("Enter your HA URL + token to show room temperature & humidity",
                12, "#9AA6B2", false));
        tile.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SetupActivity.class));
            }
        });
        roomRow.addView(tile, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void showRooms(List<HaClient.Room> rooms) {
        roomRow.removeAllViews();
        for (HaClient.Room r : rooms) {
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setBackgroundResource(R.drawable.glass_card);
            tile.setPadding(dp(14), dp(10), dp(14), dp(10));
            tile.addView(text(r.name, 12, "#8C97A4", false));
            tile.addView(text(r.ok ? r.temp : "–", 22, "#EDF0F4", true));
            LinearLayout hr = new LinearLayout(this);
            hr.setOrientation(LinearLayout.HORIZONTAL);
            hr.setGravity(Gravity.CENTER_VERTICAL);
            ImageView dv = new ImageView(this);
            dv.setImageResource(R.drawable.ic_droplet);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(13), dp(13));
            dl.rightMargin = dp(5);
            hr.addView(dv, dl);
            hr.addView(text(r.hum, 12, "#8FB8E0", false));
            tile.addView(hr);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.rightMargin = dp(10);
            roomRow.addView(tile, tlp);
        }
    }

    private View buildAppsHeader() {
        TextView h = text("Apps", 13, "#7E8894", false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16); lp.bottomMargin = dp(4);
        h.setLayoutParams(lp);
        return h;
    }

    // ---------- clock ----------
    private final Runnable clockTick = new Runnable() {
        public void run() {
            java.util.Date now = new java.util.Date();
            clockTv.setText(new java.text.SimpleDateFormat("HH:mm", Locale.US).format(now));
            String d = new java.text.SimpleDateFormat("EEEE d MMMM", EL).format(now);
            if (d.length() > 0) d = d.substring(0, 1).toUpperCase(EL) + d.substring(1);
            dateTv.setText(d);
            ui.postDelayed(this, 10 * 1000L);
        }
    };
    private void startClock() { clockTick.run(); }

    // ---------- weather / rooms loops ----------
    private final Runnable weatherLoop = new Runnable() {
        public void run() { refreshWeather(); ui.postDelayed(this, 30 * 60 * 1000L); }
    };
    private final Runnable roomLoop = new Runnable() {
        public void run() { refreshRooms(); ui.postDelayed(this, 60 * 1000L); }
    };

    private void refreshWeather() {
        net.execute(new Runnable() {
            public void run() {
                try {
                    final Weather w = Weather.fetch();
                    ui.post(new Runnable() {
                        public void run() {
                            wIcon.setImageResource(iconFor(w.code));
                            wTemp.setText(Math.round(w.tempNow) + "°");
                            wCond.setText(Weather.label(w.code) + "  ·  Μεγ " + Math.round(w.hi)
                                    + "°  Ελ " + Math.round(w.lo) + "°");
                            wWind.setText(Math.round(w.windKmh) + " χλμ/ώ " + w.windDir());
                            wRain.setText(String.format(Locale.US, "%.1f χιλ · %d%%", w.rainMm, w.precipProb));
                            wGust.setText("ριπές " + Math.round(w.gustKmh) + " χλμ/ώ");
                            fillForecast(w);
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() { wCond.setText("Μη διαθέσιμο"); }
                    });
                }
            }
        });
    }

    private void refreshRooms() {
        if (!Prefs.configured(this)) { showConnectTile(); return; }
        final String base = Prefs.base(this);
        final String token = Prefs.token(this);
        final List<String[]> rooms = Prefs.rooms(this);
        net.execute(new Runnable() {
            public void run() {
                final List<HaClient.Room> res = HaClient.fetch(base, token, rooms);
                ui.post(new Runnable() { public void run() { showRooms(res); } });
            }
        });
    }

    // ---------- speed test ----------
    private View buildSpeedPill() {
        speedPill = new LinearLayout(this);
        speedPill.setOrientation(LinearLayout.HORIZONTAL);
        speedPill.setGravity(Gravity.CENTER_VERTICAL);
        speedPill.setBackgroundResource(R.drawable.glass_card);
        speedPill.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(12);
        speedPill.setLayoutParams(lp);
        speedPill.setVisibility(View.GONE);
        return speedPill;
    }

    private View speedSeg(int icon, int tint, String val, boolean last) {
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setColorFilter(tint);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(15), dp(15));
        il.rightMargin = dp(5);
        seg.addView(iv, il);
        TextView tv = text(val, 14, "#EDF0F4", true);
        seg.addView(tv);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!last) sl.rightMargin = dp(14);
        seg.setLayoutParams(sl);
        return seg;
    }

    private void runSpeedTest() {
        if (speedRunning) return;
        speedRunning = true;
        speedBtn.setColorFilter(C_GREEN);
        speedPill.removeAllViews();
        speedPill.addView(text("Μέτρηση ταχύτητας…", 14, "#EDF0F4", true));
        speedPill.setVisibility(View.VISIBLE);
        net.execute(new Runnable() {
            public void run() {
                final SpeedTest.Result r = SpeedTest.run();
                ui.post(new Runnable() {
                    public void run() {
                        speedPill.removeAllViews();
                        if (!r.ok) {
                            speedPill.addView(text("Speed test απέτυχε", 14, "#E2574B", true));
                        } else {
                            speedPill.addView(speedSeg(R.drawable.ic_dl, C_GREEN,
                                    fmtMbps(r.downMbps), false));
                            speedPill.addView(speedSeg(R.drawable.ic_ul, Color.parseColor("#6FA8E0"),
                                    fmtMbps(r.upMbps), false));
                            speedPill.addView(speedSeg(R.drawable.ic_lat, Color.parseColor("#E6B45A"),
                                    Math.round(r.latMs) + "ms", false));
                            speedPill.addView(speedSeg(R.drawable.ic_jit, Color.parseColor("#C58AE2"),
                                    Math.round(r.jitMs) + "ms", true));
                        }
                        speedBtn.setColorFilter(C_NEUTRAL);
                        speedRunning = false;
                        ui.postDelayed(new Runnable() {
                            public void run() { speedPill.setVisibility(View.GONE); }
                        }, 5000);
                    }
                });
            }
        });
    }

    private String fmtMbps(double v) {
        if (v >= 100) return Math.round(v) + "";
        return String.format(Locale.US, "%.1f", v);
    }

    // ---------- sleep timer ----------
    private View buildSleepPill() {
        sleepPill = new LinearLayout(this);
        sleepPill.setOrientation(LinearLayout.HORIZONTAL);
        sleepPill.setGravity(Gravity.CENTER_VERTICAL);
        sleepPill.setBackgroundResource(R.drawable.glass_card);
        sleepPill.setPadding(dp(12), dp(6), dp(12), dp(6));
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_sleep);
        iv.setColorFilter(C_NEUTRAL);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(16), dp(16));
        il.rightMargin = dp(7);
        sleepPill.addView(iv, il);
        sleepPillText = text("", 14, "#EDF0F4", true);
        sleepPill.addView(sleepPillText);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(12);
        sleepPill.setLayoutParams(lp);
        sleepPill.setVisibility(View.GONE);
        return sleepPill;
    }

    private void cycleSleep() {
        int next = (sleepMin == 0) ? 15 : (sleepMin == 15) ? 30 : 0;
        if (next == 0) cancelSleep();
        else startSleep(next);
    }

    private void startSleep(int min) {
        sleepMin = min;
        sleepEndElapsed = SystemClock.elapsedRealtime() + min * 60000L;
        sleepRunning = true;
        sleepPill.setVisibility(View.VISIBLE);
        sleepBtn.setColorFilter(C_GREEN);
        ui.removeCallbacks(sleepTick);
        ui.post(sleepTick);
        Toast.makeText(this, "Ύπνος σε " + min + "′", Toast.LENGTH_SHORT).show();
    }

    private void cancelSleep() {
        sleepRunning = false;
        sleepMin = 0;
        ui.removeCallbacks(sleepTick);
        sleepPill.setVisibility(View.GONE);
        sleepBtn.setColorFilter(C_NEUTRAL);
        Toast.makeText(this, "Χρονοδιακόπτης ύπνου: ανενεργός", Toast.LENGTH_SHORT).show();
    }

    private final Runnable sleepTick = new Runnable() {
        public void run() {
            if (!sleepRunning) return;
            long rem = sleepEndElapsed - SystemClock.elapsedRealtime();
            if (rem <= 0) { fireSleep(); return; }
            long s = rem / 1000;
            sleepPillText.setText(String.format(Locale.US, "%d:%02d", s / 60, s % 60));
            ui.postDelayed(this, 1000);
        }
    };

    private void fireSleep() {
        sleepRunning = false;
        sleepPill.setVisibility(View.GONE);
        sleepBtn.setColorFilter(C_NEUTRAL);
        try {
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 100);
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 900);
            ui.postDelayed(new Runnable() { public void run() { try { tg.release(); } catch (Exception e) {} } }, 1500);
        } catch (Exception e) { /* ignore */ }
        ui.postDelayed(new Runnable() { public void run() { doSleep(); } }, 1400);
    }

    private void doSleep() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName cn = new ComponentName(this, SleepAdmin.class);
            if (dpm != null && dpm.isAdminActive(cn)) {
                dpm.lockNow();
            } else {
                Toast.makeText(this, "Ενεργοποιήστε το Sleep admin για σβήσιμο", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Can't sleep: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- status icons ----------
    private final Runnable statusLoop = new Runnable() {
        public void run() { updateStatus(); ui.postDelayed(this, 12 * 1000L); }
    };

    private void updateStatus() {
        // audio output: headset/bluetooth vs speaker
        boolean headset = isHeadset();
        audioBtn.setImageResource(headset ? R.drawable.ic_audio : R.drawable.ic_speaker);
        audioBtn.setColorFilter(C_NEUTRAL);
        // network + VPN (tailscale)
        boolean online = isOnline();
        boolean vpn = isVpnActive();
        netBtn.setColorFilter(online ? C_GREEN : C_RED);
        tsBtn.setColorFilter(vpn ? C_GREEN : C_RED);
    }

    private boolean isHeadset() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    int t = d.getType();
                    if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                            || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                            || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                            || t == AudioDeviceInfo.TYPE_USB_HEADSET) {
                        return true;
                    }
                }
                return false;
            }
            return am.isWiredHeadsetOn() || am.isBluetoothA2dpOn();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isVpnActive() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
    }

    // ---------- apps ----------
    private void loadApps() {
        PackageManager pm = getPackageManager();
        Map<String, AppItem> map = new LinkedHashMap<>();
        collect(pm, map, Intent.CATEGORY_LEANBACK_LAUNCHER);
        collect(pm, map, Intent.CATEGORY_LAUNCHER);
        apps.clear();
        apps.addAll(map.values());
        Collections.sort(apps, new Comparator<AppItem>() {
            public int compare(AppItem a, AppItem b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        adapter.notifyDataSetChanged();
    }

    private void collect(PackageManager pm, Map<String, AppItem> map, String category) {
        Intent it = new Intent(Intent.ACTION_MAIN);
        it.addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(it, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            if (map.containsKey(pkg)) continue;
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch == null) continue;
            AppItem ai = new AppItem();
            ai.pkg = pkg;
            ai.label = ri.loadLabel(pm).toString();
            try { ai.icon = ri.loadIcon(pm); } catch (Exception e) { ai.icon = null; }
            ai.intent = launch;
            map.put(pkg, ai);
        }
    }

    private void launchApp(AppItem a) {
        try {
            a.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(a.intent);
        } catch (Exception e) {
            Toast.makeText(this, "Can't open " + a.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleHidden(AppItem a) {
        if (hidden.contains(a.pkg)) hidden.remove(a.pkg);
        else hidden.add(a.pkg);
        Prefs.get(this).edit().putStringSet(Prefs.K_HIDDEN, new HashSet<>(hidden)).apply();
        adapter.notifyDataSetChanged();
    }

    private List<AppItem> visibleApps() {
        if (editMode) return apps;
        List<AppItem> v = new ArrayList<>();
        for (AppItem a : apps) if (!hidden.contains(a.pkg)) v.add(a);
        return v;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            editMode = !editMode;
            adapter.notifyDataSetChanged();
            Toast.makeText(this, editMode ? "Edit mode: long-press to hide/show"
                    : "Done", Toast.LENGTH_SHORT).show();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && editMode) {
            editMode = false;
            adapter.notifyDataSetChanged();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) return true; // stay home
        return super.onKeyDown(keyCode, e);
    }

    static class AppItem {
        String pkg, label;
        Drawable icon;
        Intent intent;
    }

    // ---------- adapter (per-tile listeners: the v1 click bug fix) ----------
    private class AppAdapter extends BaseAdapter {
        public int getCount() { return visibleApps().size(); }
        public Object getItem(int i) { return visibleApps().get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int pos, View convert, ViewGroup parent) {
            List<AppItem> list = visibleApps();
            final AppItem it = list.get(pos);
            LinearLayout cell;
            ImageView icon;
            TextView label;
            if (convert instanceof LinearLayout) {
                cell = (LinearLayout) convert;
                icon = (ImageView) cell.getChildAt(0);
                label = (TextView) cell.getChildAt(1);
            } else {
                cell = new LinearLayout(MainActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setBackgroundResource(R.drawable.app_tile_bg);
                cell.setPadding(dp(10), dp(12), dp(10), dp(10));
                icon = new ImageView(MainActivity.this);
                LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(56), dp(56));
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                cell.addView(icon, il);
                label = new TextView(MainActivity.this);
                label.setTextColor(Color.parseColor("#C7CED8"));
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                label.setGravity(Gravity.CENTER);
                label.setSingleLine(true);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = dp(6);
                cell.addView(label, ll);
                cell.setFocusable(true);
                cell.setFocusableInTouchMode(false);
                cell.setClickable(true);
                cell.setLongClickable(true);
            }
            if (it.icon != null) icon.setImageDrawable(it.icon);
            else icon.setImageResource(R.drawable.ic_launcher);
            label.setText(it.label);
            boolean isHidden = hidden.contains(it.pkg);
            cell.setAlpha(editMode && isHidden ? 0.4f : 1f);
            cell.setTag(it);
            cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    AppItem a = (AppItem) v.getTag();
                    if (editMode) toggleHidden(a);
                    else launchApp(a);
                }
            });
            cell.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    toggleHidden((AppItem) v.getTag());
                    return true;
                }
            });
            return cell;
        }
    }

    private TextView text(String s, int sp, String color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(Color.parseColor(color));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        net.shutdownNow();
    }
}
