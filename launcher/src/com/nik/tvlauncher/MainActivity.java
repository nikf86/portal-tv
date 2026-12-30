package com.nik.tvlauncher;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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

    private static final int C_GREEN = Color.parseColor("#57C98A");
    private static final int C_RED = Color.parseColor("#E2574B");
    private static final int C_ORANGE = Color.parseColor("#F2A24B");
    private static final int C_NEUTRAL = Color.parseColor("#CBD3DE");
    private static final int ST_NEUTRAL = 0, ST_GREEN = 1, ST_ORANGE = 2, ST_RED = 3;
    private final Locale EL = new Locale("el");

    private TextView clockTv, dateTv;
    private ImageButton audioBtn, netBtn, tsBtn, speedBtn, sleepBtn, settingsBtn, filesBtn;
    private LinearLayout filePill;
    private FileServer fileServer;
    private boolean fileServerOn = false;
    private LinearLayout sleepPill, speedPill;
    private TextView sleepPillText;

    private ImageView wIcon;
    private TextView wTemp, wCond, wPlace, wWind, wRain, wGust;
    private LinearLayout roomsGrid, quickGrid, appRow;

    private final List<AppItem> apps = new ArrayList<>();
    private Set<String> shownSet = new HashSet<>();
    private String movingPkg = null;   // non-null while the user is moving an app tile

    private int sleepMin = 0; private long sleepEndElapsed = 0; private boolean sleepRunning = false;
    private boolean speedRunning = false;

    private int dp(float v) { return Math.round(v * density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClipToPadding(false);
        root.setClipChildren(false);
        root.setPadding(dp(52), dp(14), dp(52), dp(24));   // overscan-safe sides; tight top so content sits high

        root.addView(buildTopBar());

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        mlp.topMargin = dp(18);
        main.setLayoutParams(mlp);
        main.addView(buildWeather(), col(1.3f));
        main.addView(buildRoomsCol(), col(1.2f));
        root.addView(main);

        root.addView(sectionLabel("Εφαρμογές", dp(16)));
        root.addView(buildAppRail());

        setContentView(root);

        loadApps();
        // clock + polling start in onResume (and pause in onPause) to spare the low-RAM box
    }

    private LinearLayout.LayoutParams col(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.leftMargin = dp(8); lp.rightMargin = dp(8);
        return lp;
    }

    // ===== top bar =====
    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false); bar.setClipToPadding(false);

        LinearLayout cb = new LinearLayout(this);
        cb.setOrientation(LinearLayout.VERTICAL);
        clockTv = text("", 38, "#EDF0F4", true);
        dateTv = text("", 14, "#8C97A6", false);
        cb.addView(clockTv); cb.addView(dateTv);
        bar.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout ctr = new LinearLayout(this);
        ctr.setOrientation(LinearLayout.HORIZONTAL);
        ctr.setGravity(Gravity.CENTER_VERTICAL);
        ctr.setClipChildren(false); ctr.setClipToPadding(false);
        speedPill = buildPill(); sleepPill = buildPill(); filePill = buildPill();
        ctr.addView(filePill); ctr.addView(speedPill); ctr.addView(sleepPill);
        ctr.addView(controlIcon(R.drawable.ic_audio, "audio", "Έξοδος ήχου"));
        ctr.addView(controlIcon(R.drawable.ic_network, "network", "WiFi"));
        ctr.addView(controlIcon(R.drawable.ic_speed, "speed", "Speedtest"));
        ctr.addView(controlIcon(R.drawable.ic_child, "sleep", "Παιδικό χρονόμετρο"));
        ctr.addView(controlIcon(R.drawable.ic_settings, "settings", "Ρυθμίσεις"));
        ctr.addView(controlIcon(R.drawable.ic_tailscale, "tailscale", "Tailscale"));
        ctr.addView(controlIcon(R.drawable.ic_folder, "files", "Μεταφορά αρχείων"));
        bar.addView(ctr);
        return bar;
    }

    private int CIRCLE() { return dp(52); }   // +20% over the old 44dp

    private View controlIcon(int res, final String kind, String label) {
        final ImageButton ib = new ImageButton(this);
        ib.setImageResource(res);
        ib.setBackgroundResource(R.drawable.circle_ctrl);
        ib.setColorFilter(C_NEUTRAL);
        ib.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int s = CIRCLE();
        ib.setLayoutParams(new FrameLayout.LayoutParams(s, s));
        int p = dp(13);
        ib.setPadding(p, p, p, p);
        ib.setFocusable(true);
        ib.setOnClickListener(v -> doControl(kind));
        if (kind.equals("settings"))
            ib.setOnLongClickListener(v -> { startActivity(new Intent(this, SetupActivity.class)); return true; });
        if (kind.equals("audio"))
            ib.setOnLongClickListener(v -> { openAudioPicker(); return true; });
        if (kind.equals("files"))
            ib.setOnLongClickListener(v -> {
                if (Prefs.lite(this)) toast("Εξερεύνηση αρχείων: ανενεργή (λειτουργία χαμηλής μνήμης)");
                else startActivity(new Intent(this, FilesActivity.class));
                return true;
            });

        // focus label: below the icon, aligned to its left edge, shown only while focused
        final TextView lab = text(label, 12, "#EDF0F4", false);
        lab.setSingleLine(true);
        lab.setVisibility(View.GONE);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.gravity = Gravity.START | Gravity.TOP;
        llp.topMargin = s + dp(6);
        lab.setLayoutParams(llp);
        ib.setOnFocusChangeListener((v, has) -> lab.setVisibility(has ? View.VISIBLE : View.GONE));

        FrameLayout box = new FrameLayout(this);
        box.setClipChildren(false); box.setClipToPadding(false);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(s, s);
        blp.leftMargin = dp(12);
        box.setLayoutParams(blp);
        box.addView(ib); box.addView(lab);

        switch (kind) {
            case "audio": audioBtn = ib; break;
            case "network": netBtn = ib; break;
            case "tailscale": tsBtn = ib; break;
            case "speed": speedBtn = ib; break;
            case "sleep": sleepBtn = ib; break;
            case "settings": settingsBtn = ib; break;
            case "files": filesBtn = ib; break;
        }
        return box;
    }

    private LinearLayout buildPill() {
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackgroundResource(R.drawable.pill_bg);
        pill.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, CIRCLE());   // height matches circular icons
        lp.leftMargin = dp(10);
        pill.setLayoutParams(lp);
        pill.setVisibility(View.GONE);
        return pill;
    }

    private void doControl(String kind) {
        try {
            switch (kind) {
                case "audio": cycleAudioOutput(); break;
                case "network": startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); break;
                case "tailscale": {
                    Intent i = getPackageManager().getLaunchIntentForPackage("com.tailscale.ipn");
                    if (i != null) startActivity(i); else toast("Tailscale not installed");
                    break;
                }
                case "speed": runSpeedTest(); break;
                case "sleep": cycleSleep(); break;
                case "files": toggleFileServer(); break;
                case "settings": startActivity(new Intent(Settings.ACTION_SETTINGS)); break;
            }
        } catch (Exception e) { toast("Can't open " + kind); }
    }

    // ===== file transfer server (Mac / iPhone -> TV Downloads) =====
    private void toggleFileServer() {
        if (fileServerOn) {
            if (fileServer != null) fileServer.stopServer();
            fileServer = null; fileServerOn = false;
            if (filePill != null) filePill.setVisibility(View.GONE);
            applyState(filesBtn, ST_NEUTRAL);
            toast("Μεταφορά αρχείων: ανενεργή");
        } else {
            fileServer = new FileServer(this);
            fileServer.start();
            fileServerOn = true;
            String url = "http://" + FileServer.localIp() + ":" + FileServer.PORT;
            if (filePill != null) {
                filePill.removeAllViews();
                TextView t = text("\uD83D\uDCC1  " + url, 14, "#EDF0F4", true);
                t.setSingleLine(true);
                filePill.addView(t);
                filePill.setVisibility(View.VISIBLE);
            }
            applyState(filesBtn, ST_GREEN);
            toast("Ανοίξτε στο Safari: " + url);
        }
    }

    // ===== audio output cycle =====
    private void openAudioPicker() {
        try {
            Intent i = new Intent();
            i.setClassName("com.android.systemui", "com.android.systemui.tv.media.TvMediaOutputDialogActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) { toast("Δεν βρέθηκε επιλογέας ήχου"); }
    }

    private void cycleAudioOutput() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null || Build.VERSION.SDK_INT < 31) { openAudioPicker(); return; }
        try {
            List<AudioDeviceInfo> devs = am.getAvailableCommunicationDevices();
            if (devs == null || devs.isEmpty()) { openAudioPicker(); return; }
            AudioDeviceInfo cur = am.getCommunicationDevice();
            int idx = 0;
            if (cur != null)
                for (int i = 0; i < devs.size(); i++) if (devs.get(i).getId() == cur.getId()) idx = i;
            AudioDeviceInfo next = devs.get((idx + 1) % devs.size());
            boolean ok = am.setCommunicationDevice(next);
            toast("Ήχος → " + audioName(next));
            updateStatus();
            if (!ok) openAudioPicker();
        } catch (Exception e) { openAudioPicker(); }
    }

    private String audioName(AudioDeviceInfo d) {
        switch (d.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "Ηχείο TV";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "Ακουστικά";
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_USB_DEVICE: return "USB";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "Bluetooth";
            case AudioDeviceInfo.TYPE_HDMI:
            case AudioDeviceInfo.TYPE_HDMI_ARC: return "HDMI";
            default:
                CharSequence p = d.getProductName();
                return p != null ? p.toString() : "Έξοδος";
        }
    }

    // ===== weather =====
    private View buildWeather() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundResource(R.drawable.glass_card);
        c.setPadding(dp(20), dp(18), dp(20), dp(16));

        LinearLayout wtop = new LinearLayout(this);
        wtop.setOrientation(LinearLayout.HORIZONTAL);
        wtop.setGravity(Gravity.CENTER_VERTICAL);
        wIcon = new ImageView(this);
        wIcon.setImageResource(R.drawable.ic_w_cloud);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(52), dp(52));
        il.rightMargin = dp(12);
        wtop.addView(wIcon, il);
        LinearLayout wt = new LinearLayout(this); wt.setOrientation(LinearLayout.VERTICAL);
        wt.addView(wTemp = text("–°", 38, "#EDF0F4", true));
        wt.addView(wCond = text("Φόρτωση…", 15, "#AEB8C6", false));
        wt.addView(wPlace = text("Χωραφάκια · Αεροδρόμιο Χανίων", 12, "#7C8798", false));
        wtop.addView(wt);
        c.addView(wtop);

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        stats.setLayoutParams(slp);
        wRain = statChip(stats, R.drawable.ic_droplet, "Βροχή", "–");
        wWind = statChip(stats, R.drawable.ic_wind, "Άνεμος", "–");
        wGust = statChip(stats, R.drawable.ic_gust, "Ριπές", "–");
        c.addView(stats);
        return c;
    }

    private TextView statChip(LinearLayout parent, int icon, String label, String val) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor("#33000000"));
        g.setCornerRadius(dp(14));
        chip.setBackground(g);
        chip.setPadding(dp(11), dp(8), dp(11), dp(8));
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iv = new ImageView(this); iv.setImageResource(icon); iv.setColorFilter(Color.parseColor("#8FB7E6"));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(14), dp(14)); il.rightMargin = dp(5);
        row.addView(iv, il);
        row.addView(text(label, 10, "#8A94A6", false));
        chip.addView(row);
        TextView v = text(val, 14, "#ECEFF3", true);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.addView(v);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.rightMargin = dp(8);
        parent.addView(chip, clp);
        return v;
    }

    // ===== rooms =====
    private TextView roomStatusTv;

    private View buildRoomsCol() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(sectionLabel("Δωμάτια", 0),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        roomStatusTv = text("", 11, "#8A94A6", false);
        hdr.addView(roomStatusTv);
        c.addView(hdr);
        roomsGrid = new LinearLayout(this);
        roomsGrid.setOrientation(LinearLayout.VERTICAL);
        c.addView(roomsGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return c;
    }

    private void showConnectTile() {
        roomsGrid.removeAllViews();
        LinearLayout t = glassTile();
        t.setGravity(Gravity.CENTER);
        t.setFocusable(false);
        t.setClickable(false);
        t.setBackgroundResource(R.drawable.app_tile_bg);
        t.addView(text("Σύνδεση Home Assistant", 15, "#EDF0F4", true));
        t.addView(text("Κρατήστε πατημένο το ⚙ για ρυθμίσεις", 11, "#9AA6B2", false));
        // HA section is display-only: open Setup via long-press on the settings icon.
        roomsGrid.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void showRooms(List<HaClient.Room> rooms) {
        if (roomStatusTv != null) {
            String s = HaClient.lastStatus;
            roomStatusTv.setText(s);
            roomStatusTv.setTextColor(Color.parseColor(
                    s.startsWith("OK") ? "#57C98A" : "#E2854B"));
        }
        roomsGrid.removeAllViews();
        int[] tints = {Color.parseColor("#F2A65C"), Color.parseColor("#7FB2E6"),
                Color.parseColor("#6FE3B8"), Color.parseColor("#F2A65C")};
        int n = Math.min(4, rooms.size());
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int ci = 0; ci < 2; ci++) {
                int i = r * 2 + ci;
                LinearLayout cell;
                if (i < n) cell = roomTile(rooms.get(i), tints[i % tints.length]);
                else { cell = glassTile(); cell.setVisibility(View.INVISIBLE); }
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                clp.rightMargin = (ci == 0) ? dp(8) : 0;
                row.addView(cell, clp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            rlp.bottomMargin = (r == 0) ? dp(8) : 0;
            roomsGrid.addView(row, rlp);
        }
    }

    private LinearLayout roomTile(HaClient.Room room, int tint) {
        LinearLayout t = glassTile();
        t.addView(circleBadge(dp(40), tint, R.drawable.ic_temp));
        LinearLayout sp = new LinearLayout(this);
        t.addView(sp, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        t.addView(text(room.name, 13, "#8C97A6", false));
        LinearLayout tr = new LinearLayout(this); tr.setOrientation(LinearLayout.HORIZONTAL);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        tr.addView(text(room.ok ? room.temp : "–", 20, "#ECEFF3", true));
        TextView h = text("  " + room.hum, 12, "#6FC0E6", false);
        tr.addView(h);
        t.addView(tr);
        t.setFocusable(false); t.setClickable(false);   // HA tiles are display-only
        t.setBackgroundResource(R.drawable.room_tile_bg);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        return t;
    }

    private LinearLayout glassTile() {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setBackgroundResource(R.drawable.glass_card);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        return t;
    }

    private ImageView circleBadge(int size, int tint, int iconRes) {
        ImageView iv = new ImageView(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor((0x38 << 24) | (tint & 0xFFFFFF));
        iv.setBackground(g);
        iv.setImageResource(iconRes);
        iv.setColorFilter(tint);
        int pad = Math.round(size * 0.24f);
        iv.setPadding(pad, pad, pad, pad);
        iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return iv;
    }

    // ===== quick controls =====
    private View buildQuickCol() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.addView(sectionLabel("Γρήγορα", 0));
        quickGrid = new LinearLayout(this);
        quickGrid.setOrientation(LinearLayout.VERTICAL);
        c.addView(quickGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        buildQuickTiles();
        return c;
    }

    private void buildQuickTiles() {
        quickGrid.removeAllViews();
        List<String[]> items = Prefs.quick(this);
        int[] tints = {C_GREEN, Color.parseColor("#F2A65C"),
                Color.parseColor("#7FB2E6"), Color.parseColor("#B9C2CF")};
        for (int i = 0; i < items.size(); i++) {
            final String[] q = items.get(i);
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.HORIZONTAL);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setBackgroundResource(R.drawable.app_tile_bg);
            t.setPadding(dp(14), dp(10), dp(14), dp(10));
            t.setFocusable(true); t.setClickable(true);
            t.addView(circleBadge(dp(40), tints[i % tints.length], quickIcon(q[1])));
            LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams txlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            txlp.leftMargin = dp(12);
            tx.addView(text(q[0], 13, "#ECEFF3", true));
            tx.addView(text("tap", 10, "#939DAC", false));
            t.addView(tx, txlp);
            t.setOnClickListener(v -> doQuick(q));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            lp.bottomMargin = (i < items.size() - 1) ? dp(8) : 0;
            quickGrid.addView(t, lp);
        }
    }

    private int quickIcon(String key) {
        if ("bulb".equals(key)) return R.drawable.ic_bulb;
        if ("heat".equals(key)) return R.drawable.ic_heat;
        if ("scene".equals(key)) return R.drawable.ic_scene;
        if ("power".equals(key)) return R.drawable.ic_power;
        return R.drawable.ic_bulb;
    }

    private void doQuick(final String[] q) {
        if (!Prefs.configured(this)) { startActivity(new Intent(this, SetupActivity.class)); return; }
        final String base = Prefs.base(this), token = Prefs.token(this);
        final String[] ds = q[2].split("\\.", 2);
        if (ds.length < 2) { toast("Λάθος ρύθμιση"); return; }
        net.execute(() -> {
            final boolean ok = HaClient.callService(base, token, ds[0], ds[1], q[3]);
            ui.post(() -> toast(ok ? q[0] + " ✓" : q[0] + " ✗"));
        });
    }

    // ===== app rail =====
    private View buildAppRail() {
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setClipChildren(false); sv.setClipToPadding(false);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svlp.topMargin = dp(6);
        sv.setLayoutParams(svlp);
        appRow = new LinearLayout(this);
        appRow.setOrientation(LinearLayout.HORIZONTAL);
        appRow.setClipChildren(false); appRow.setClipToPadding(false);
        appRow.setPadding(dp(6), dp(14), dp(6), dp(16));
        sv.addView(appRow);
        return sv;
    }

    private void rebuildAppRow() {
        appRow.removeAllViews();
        for (AppItem a : visibleApps()) appRow.addView(appTile(a));
        appRow.addView(addTile());
        if (movingPkg != null) ui.post(() -> focusAppTile(movingPkg));
    }

    private void focusAppTile(String pkg) {
        for (int i = 0; i < appRow.getChildCount(); i++) {
            View c = appRow.getChildAt(i);
            Object t = c.getTag();
            if (t instanceof AppItem && ((AppItem) t).pkg.equals(pkg)) { c.requestFocus(); return; }
        }
    }

    private void enterMove(String pkg) {
        movingPkg = pkg;
        rebuildAppRow();
        toast("Μετακίνηση: ◀ ▶ για μετακίνηση, OK για ολοκλήρωση");
    }
    private void exitMove() {
        movingPkg = null;
        rebuildAppRow();
        toast("Αποθηκεύτηκε");
    }
    private void moveApp(String pkg, int dir) {
        List<String> order = new ArrayList<>();
        for (AppItem a : visibleApps()) order.add(a.pkg);
        int i = order.indexOf(pkg);
        int j = i + dir;
        if (i < 0 || j < 0 || j >= order.size()) return;   // clamp at ends
        order.remove(i); order.add(j, pkg);
        Prefs.saveOrder(this, order);
        rebuildAppRow();
    }

    private static final int ICON = 62, RING = 78;

    private final java.util.Map<String, android.graphics.Bitmap> iconCache = new java.util.HashMap<>();

    /** circular icon cell with a glowing focus ring. */
    private View circleCell(Drawable iconDr, int iconRes, int tint, final String label, boolean dashed, String cacheKey) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);

        final android.widget.FrameLayout ring = new android.widget.FrameLayout(this);
        ring.setBackgroundResource(R.drawable.circle_focus);
        int pad = (RING - ICON) / 2;
        ring.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));

        android.widget.FrameLayout circ = new android.widget.FrameLayout(this);
        GradientDrawable og = new GradientDrawable();
        og.setShape(GradientDrawable.OVAL);
        og.setColor(tint);
        if (dashed) og.setStroke(dp(2), Color.parseColor("#5A6B86"), dp(6), dp(5));
        circ.setBackground(og);
        circ.setClipToOutline(true);
        circ.setClipChildren(true);
        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (!dashed && iconDr != null) {
            android.graphics.Bitmap bm = cacheKey != null ? iconCache.get(cacheKey) : null;
            if (bm == null) { bm = circularBitmap(iconDr, dp(ICON)); if (cacheKey != null) iconCache.put(cacheKey, bm); }
            icon.setImageBitmap(bm);
        }
        else if (iconDr != null) icon.setImageDrawable(iconDr);
        else icon.setImageResource(iconRes);
        int ipad = dashed ? dp(20) : 0;
        icon.setPadding(ipad, ipad, ipad, ipad);
        if (dashed) icon.setColorFilter(Color.parseColor("#9FB0C6"));
        circ.addView(icon, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ring.addView(circ, new android.widget.FrameLayout.LayoutParams(dp(ICON), dp(ICON), Gravity.CENTER));
        cell.addView(ring, new LinearLayout.LayoutParams(dp(RING), dp(RING)));

        final TextView lab = text(label, 11, "#B9C2CF", false);
        lab.setGravity(Gravity.CENTER);
        lab.setSingleLine(true);
        lab.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(RING), ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(5);
        cell.addView(lab, llp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = dp(12);
        cell.setLayoutParams(clp);
        cell.setFocusable(true); cell.setClickable(true);
        cell.setOnFocusChangeListener((v, has) -> {
            ring.setSelected(has);
            lab.setTextColor(Color.parseColor(has ? "#FFFFFF" : "#B9C2CF"));
        });
        return cell;
    }

    private android.graphics.Bitmap circularBitmap(Drawable d, int size) {
        if (size <= 0) size = dp(ICON);
        android.graphics.Bitmap src = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas sc = new android.graphics.Canvas(src);
        d.setBounds(0, 0, size, size);
        d.draw(sc);
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(out);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.BitmapShader(src,
                android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
        c.drawCircle(size / 2f, size / 2f, size / 2f, p);
        return out;
    }

    private View appTile(final AppItem a) {
        View cell = circleCell(a.icon, R.drawable.ic_launcher, Color.parseColor("#2233405A"), a.label, false, a.pkg);
        cell.setLongClickable(true);
        cell.setTag(a);
        final boolean moving = a.pkg.equals(movingPkg);
        if (moving) {                      // "picked up" look while being moved
            cell.setSelected(true);
            cell.setTranslationY(-dp(10));
            cell.setAlpha(0.9f);
        }
        cell.setOnClickListener(v -> {
            if (movingPkg != null) exitMove();          // OK drops the tile
            else launchApp((AppItem) v.getTag());
        });
        cell.setOnLongClickListener(v -> {
            if (movingPkg == null) enterMove(a.pkg);     // long-press picks it up
            else exitMove();
            return true;
        });
        cell.setOnKeyListener((v, code, ev) -> {
            if (movingPkg == null || ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (!a.pkg.equals(movingPkg)) return false;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT:  moveApp(a.pkg, -1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: moveApp(a.pkg, +1); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_BACK:       exitMove(); return true;
            }
            return false;
        });
        return cell;
    }

    private View addTile() {
        View cell = circleCell(null, R.drawable.ic_add, Color.parseColor("#1F2A3D"), "Προσθήκη", true, null);
        cell.setOnClickListener(v -> startActivity(new Intent(this, AppsActivity.class)));
        return cell;
    }

    private View sectionLabel(String s, int topMargin) {
        TextView t = text(s, 13, "#8A94A6", false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin; lp.bottomMargin = dp(8); lp.leftMargin = dp(2);
        t.setLayoutParams(lp);
        return t;
    }

    // ===== clock =====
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

    // ===== loops =====
    private final Runnable weatherLoop = new Runnable() { public void run() { refreshWeather(); ui.postDelayed(this, 30 * 60 * 1000L); } };
    private final Runnable roomLoop = new Runnable() { public void run() { refreshRooms(); ui.postDelayed(this, 60 * 1000L); } };
    private final Runnable statusLoop = new Runnable() { public void run() { updateStatus(); ui.postDelayed(this, 10 * 1000L); } };

    private void refreshWeather() {
        net.execute(() -> {
            try {
                final Weather w = Weather.fetch();
                ui.post(() -> {
                    wIcon.setImageResource(Weather.iconFor(w.code));
                    wTemp.setText(Math.round(w.tempNow) + "°");
                    wCond.setText(Weather.label(w.code) + " · αίσθηση " + Math.round(w.tempNow) + "°");
                    wRain.setText(String.format(Locale.US, "%.1f mm", w.rainMm));
                    wWind.setText(Math.round(w.windKmh) + " χλμ/ώ " + w.windDir());
                    wGust.setText(Math.round(w.gustKmh) + " χλμ/ώ");
                });
            } catch (Exception e) {
                ui.post(() -> wCond.setText("Μη διαθέσιμο"));
            }
        });
    }

    private void refreshRooms() {
        if (!Prefs.configured(this)) { showConnectTile(); return; }
        final String base = Prefs.base(this), token = Prefs.token(this);
        final List<String[]> rooms = Prefs.rooms(this);
        net.execute(() -> {
            final List<HaClient.Room> res = HaClient.fetch(base, token, rooms);
            ui.post(() -> showRooms(res));
        });
    }

    // ===== status icons (with flashing) =====
    private void updateStatus() {
        // auto-stop the file-transfer server after 10 min of no uploads
        if (fileServerOn && fileServer != null
                && System.currentTimeMillis() - fileServer.lastActivity > 600000L) {
            toggleFileServer();
        }
        audioBtn.setImageResource(isHeadset() ? R.drawable.ic_audio : R.drawable.ic_speaker);
        applyState(audioBtn, ST_NEUTRAL);
        int[] n = netState();
        applyState(netBtn, n[0]);
        applyState(tsBtn, isVpnActive() ? ST_GREEN : ST_RED);
    }

    private void applyState(ImageButton b, int state) {
        Integer prev = (Integer) b.getTag();
        if (prev != null && prev == state) return;
        b.setTag(state);
        b.clearAnimation();
        if (state == ST_GREEN) { b.setColorFilter(C_GREEN); b.setAlpha(1f); }
        else if (state == ST_NEUTRAL) { b.setColorFilter(C_NEUTRAL); b.setAlpha(1f); }
        else {
            b.setColorFilter(state == ST_RED ? C_RED : C_ORANGE);
            AlphaAnimation a = new AlphaAnimation(1f, 0.2f);
            a.setDuration(550); a.setRepeatMode(Animation.REVERSE); a.setRepeatCount(Animation.INFINITE);
            b.startAnimation(a);
        }
    }

    /** returns {state} for wifi icon: green validated, orange connected-no-internet, red offline. */
    private int[] netState() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            Network act = cm != null ? cm.getActiveNetwork() : null;
            NetworkCapabilities nc = act != null ? cm.getNetworkCapabilities(act) : null;
            if (nc == null) return new int[]{ST_RED};
            if (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return new int[]{ST_GREEN};
            return new int[]{ST_ORANGE};
        } catch (Exception e) { return new int[]{ST_RED}; }
    }

    private boolean isHeadset() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    int t = d.getType();
                    if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                            || t == AudioDeviceInfo.TYPE_USB_HEADSET) return true;
                }
                return false;
            }
            return am.isWiredHeadsetOn() || am.isBluetoothA2dpOn();
        } catch (Exception e) { return false; }
    }

    private boolean isVpnActive() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            for (Network nw : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(nw);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
            return false;
        } catch (Exception e) { return false; }
    }

    @Override protected void onResume() {
        super.onResume();
        shownSet = Prefs.shown(this);
        if (appRow != null) rebuildAppRow();
        ensureTailscale();  // nudge the VPN up so HA is reachable while the launcher is active
        startLoops();       // immediate refresh + (re)start periodic updates
    }

    private long lastTsNudge = 0L;

    /**
     * Ask Tailscale to (re)connect whenever the launcher is in front, so HA over the tailnet
     * stays reachable. Uses Tailscale's public automation receiver — it only takes effect once
     * the user has signed in and granted the VPN permission; otherwise it is a harmless no-op.
     * Nothing here can force a connection without Tailscale's own consent.
     */
    private void ensureTailscale() {
        try {
            if (getPackageManager().getLaunchIntentForPackage("com.tailscale.ipn") == null) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastTsNudge < 20000L) return;   // at most once per 20s
            lastTsNudge = now;
            Intent i = new Intent("com.tailscale.ipn.CONNECT_VPN");
            i.setClassName("com.tailscale.ipn", "com.tailscale.ipn.IPNReceiver");
            sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    @Override protected void onPause() {
        super.onPause();
        stopLoops();        // stop polling while backgrounded to spare the low-RAM box
    }

    /** Start the clock + status/room/weather polling (also refreshes immediately). */
    private void startLoops() {
        stopLoops();
        clockTick.run();        // clock + reposts every 10s
        statusLoop.run();       // status now + every 10s
        roomLoop.run();         // rooms now + every 60s
        weatherLoop.run();      // weather now + every 30min
    }

    private void stopLoops() {
        ui.removeCallbacks(clockTick);
        ui.removeCallbacks(statusLoop);
        ui.removeCallbacks(roomLoop);
        ui.removeCallbacks(weatherLoop);
    }

    // ===== sleep timer =====
    private void cycleSleep() {
        int next = (sleepMin == 0) ? 15 : (sleepMin == 15) ? 30 : 0;
        if (next == 0) cancelSleep(); else startSleep(next);
    }
    private void startSleep(int min) {
        sleepMin = min; sleepEndElapsed = SystemClock.elapsedRealtime() + min * 60000L; sleepRunning = true;
        showPill(sleepPill, R.drawable.ic_child, "");
        sleepPillText = (TextView) ((LinearLayout) sleepPill).getChildAt(1);
        sleepBtn.setColorFilter(C_GREEN);
        ui.removeCallbacks(sleepTick); ui.post(sleepTick);
        toast("Ύπνος σε " + min + "′");
    }
    private void cancelSleep() {
        sleepRunning = false; sleepMin = 0; ui.removeCallbacks(sleepTick);
        sleepPill.setVisibility(View.GONE); sleepBtn.setColorFilter(C_NEUTRAL);
        toast("Χρονοδιακόπτης ύπνου: ανενεργός");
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
        sleepRunning = false; sleepPill.setVisibility(View.GONE); sleepBtn.setColorFilter(C_NEUTRAL);
        try {
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 100);
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 900);
            ui.postDelayed(() -> { try { tg.release(); } catch (Exception e) {} }, 1500);
        } catch (Exception e) {}
        ui.postDelayed(this::doSleep, 1400);
    }
    private void doSleep() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName cn = new ComponentName(this, SleepAdmin.class);
            if (dpm != null && dpm.isAdminActive(cn)) dpm.lockNow();
            else toast("Ενεργοποιήστε το Sleep admin");
        } catch (Exception e) { toast("Sleep error"); }
    }

    // ===== speed test =====
    private void runSpeedTest() {
        if (speedRunning) return;
        speedRunning = true; speedBtn.setColorFilter(C_GREEN);
        speedPill.removeAllViews();
        speedPill.addView(text("Μέτρηση…", 16, "#EDF0F4", true));
        speedPill.setVisibility(View.VISIBLE);
        net.execute(() -> {
            final SpeedTest.Result r = SpeedTest.run();
            ui.post(() -> {
                speedPill.removeAllViews();
                if (!r.ok) speedPill.addView(text("Speed test ✗", 16, "#E2574B", true));
                else {
                    speedSeg(R.drawable.ic_dl, C_GREEN, fmtMbps(r.downMbps));
                    speedSeg(R.drawable.ic_ul, Color.parseColor("#6FA8E0"), fmtMbps(r.upMbps));
                    speedSeg(R.drawable.ic_lat, Color.parseColor("#E6B45A"), Math.round(r.latMs) + "ms");
                    speedSeg(R.drawable.ic_jit, Color.parseColor("#C58AE2"), Math.round(r.jitMs) + "ms");
                }
                speedBtn.setColorFilter(C_NEUTRAL); speedRunning = false;
                ui.postDelayed(() -> speedPill.setVisibility(View.GONE), 5000);
            });
        });
    }
    private void speedSeg(int icon, int tint, String val) {
        ImageView iv = new ImageView(this); iv.setImageResource(icon); iv.setColorFilter(tint);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(18), dp(18));
        il.rightMargin = dp(5); il.leftMargin = speedPill.getChildCount() > 0 ? dp(12) : 0;
        speedPill.addView(iv, il);
        speedPill.addView(text(val, 16, "#ECEFF3", true));
    }
    private String fmtMbps(double v) { return v >= 100 ? Math.round(v) + "" : String.format(Locale.US, "%.1f", v); }

    private void showPill(LinearLayout pill, int icon, String val) {
        pill.removeAllViews();
        ImageView iv = new ImageView(this); iv.setImageResource(icon); iv.setColorFilter(C_NEUTRAL);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(20), dp(20)); il.rightMargin = dp(8);
        pill.addView(iv, il);
        pill.addView(text(val, 16, "#EDF0F4", true));
        pill.setVisibility(View.VISIBLE);
    }

    // ===== apps =====
    // Comprehensive: every installed app that has a launch intent (TV + phone apps).
    static List<AppItem> allLaunchable(PackageManager pm, String self) {
        Map<String, AppItem> map = new LinkedHashMap<>();
        for (android.content.pm.ApplicationInfo info : pm.getInstalledApplications(0)) {
            String pkg = info.packageName;
            if (pkg.equals(self) || map.containsKey(pkg)) continue;
            Intent launch = pm.getLeanbackLaunchIntentForPackage(pkg);
            boolean leanback = launch != null;
            if (launch == null) launch = pm.getLaunchIntentForPackage(pkg);
            if (launch == null) continue;
            AppItem ai = new AppItem();
            ai.pkg = pkg; ai.intent = launch; ai.leanback = leanback;
            try { ai.label = pm.getApplicationLabel(info).toString(); } catch (Exception e) { ai.label = pkg; }
            try { ai.icon = pm.getApplicationIcon(info); } catch (Exception e) { ai.icon = null; }
            map.put(pkg, ai);
        }
        List<AppItem> out = new ArrayList<>(map.values());
        Collections.sort(out, new Comparator<AppItem>() {
            public int compare(AppItem a, AppItem b) { return a.label.compareToIgnoreCase(b.label); }
        });
        return out;
    }

    private void loadApps() {
        apps.clear();
        apps.addAll(allLaunchable(getPackageManager(), getPackageName()));
        // First run: default the rail to the TV (leanback) apps; user curates with the + picker.
        if (!Prefs.hasShown(this)) {
            Set<String> def = new HashSet<>();
            for (AppItem a : apps) if (a.leanback) def.add(a.pkg);
            if (def.isEmpty()) for (AppItem a : apps) def.add(a.pkg);
            Prefs.saveShown(this, def);
        }
        shownSet = Prefs.shown(this);
        rebuildAppRow();
    }
    private void launchApp(AppItem a) {
        try { a.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(a.intent); }
        catch (Exception e) { toast("Can't open " + a.label); }
    }
    private List<AppItem> visibleApps() {
        Map<String, AppItem> byPkg = new LinkedHashMap<>();
        for (AppItem a : apps) if (shownSet.contains(a.pkg)) byPkg.put(a.pkg, a);
        List<AppItem> v = new ArrayList<>();
        for (String pkg : Prefs.order(this)) {        // stored order first
            AppItem a = byPkg.remove(pkg);
            if (a != null) v.add(a);
        }
        v.addAll(byPkg.values());                      // any new/unordered apps after
        return v;
    }


    @Override public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            startActivity(new Intent(this, AppsActivity.class));
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) return true;
        return super.onKeyDown(keyCode, e);
    }

    static class AppItem { String pkg, label; Drawable icon; Intent intent; boolean leanback; }

    private TextView text(String s, int sp, String color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s); tv.setTextColor(Color.parseColor(color));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        net.shutdownNow();
        if (fileServer != null) fileServer.stopServer();
    }
}
