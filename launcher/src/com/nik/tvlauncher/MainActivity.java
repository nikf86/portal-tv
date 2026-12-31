package com.nik.tvlauncher;

import android.app.Activity;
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

    private TextView clockTv, dateTv, watchTv;
    private ImageButton audioBtn, netBtn, tsBtn, speedBtn, settingsBtn, filesBtn;
    private ConnectivityManager.NetworkCallback netCb;
    private LinearLayout filePill;
    private FileServer fileServer;
    private boolean fileServerOn = false;
    private LinearLayout speedPill;

    private ImageView wIcon;
    private TextView wTemp, wCond, wPlace, wWind, wRain, wGust, wRange;
    private RainStrip rainStrip;
    private LinearLayout roomsGrid, appRow;

    private final List<AppItem> apps = new ArrayList<>();
    private Set<String> shownSet = new HashSet<>();
    private String movingPkg = null;
    private long moveEnterMs = 0L;
    // After a long-press opens move mode, the remote keeps sending center-key events
    // (auto-repeat while held, plus the release). Ignore center/OK for this long so those
    // strays don't instantly finish the move. The user still has unlimited time to reposition.
    private static final long MOVE_GUARD_MS = 1000L;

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
        root.setPadding(dp(52), dp(14), dp(52), dp(24));

        root.addView(buildTopBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        mlp.topMargin = dp(18);
        main.setLayoutParams(mlp);

        // Left column = compact weather card (with the rain graph on its right), then empty
        // reserved space below for future widgets.
        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.addView(buildWeather(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View reserved = new View(this);           // intentionally empty — room for more cards later
        leftCol.addView(reserved, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        main.addView(leftCol, col(1.3f));
        main.addView(buildRoomsCol(), col(1.2f));   // rooms stretch to the full row height
        root.addView(main);

        root.addView(buildAppRail());

        watchTv = text("", 12, "#6E7A88", false);
        watchTv.setGravity(Gravity.END);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = dp(10);
        watchTv.setLayoutParams(wlp);
        watchTv.setFocusable(false);
        watchTv.setFocusableInTouchMode(false);
        root.addView(watchTv);

        setContentView(root);

        loadApps();
    }

    private LinearLayout.LayoutParams col(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.leftMargin = dp(8); lp.rightMargin = dp(8);
        return lp;
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false); bar.setClipToPadding(false);

        LinearLayout cb = new LinearLayout(this);
        cb.setOrientation(LinearLayout.VERTICAL);
        clockTv = text("", 38, "#EDF0F4", true);
        clockTv.setIncludeFontPadding(false);   // drop the big font padding so the date isn't cropped
        dateTv = text("", 14, "#8C97A6", false);
        dateTv.setIncludeFontPadding(false);
        cb.addView(clockTv);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(3);                   // sit just under the time
        cb.addView(dateTv, dlp);
        bar.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout ctr = new LinearLayout(this);
        ctr.setOrientation(LinearLayout.HORIZONTAL);
        ctr.setGravity(Gravity.CENTER_VERTICAL);
        ctr.setClipChildren(false); ctr.setClipToPadding(false);
        speedPill = buildPill(); filePill = buildPill();
        ctr.addView(filePill); ctr.addView(speedPill);
        ctr.addView(controlIcon(R.drawable.ic_audio, "audio", "Έξοδος ήχου"));
        ctr.addView(controlIcon(R.drawable.ic_network, "network", "WiFi"));
        ctr.addView(controlIcon(R.drawable.ic_speed, "speed", "Speedtest"));
        ctr.addView(controlIcon(R.drawable.ic_settings, "settings", "Ρυθμίσεις"));
        ctr.addView(controlIcon(R.drawable.ic_tailscale, "tailscale", "Tailscale"));
        ctr.addView(controlIcon(R.drawable.ic_folder, "files", "Μεταφορά αρχείων"));
        ctr.addView(controlIcon(R.drawable.ic_reboot, "reboot", "Επανεκκίνηση"));
        bar.addView(ctr);
        return bar;
    }

    private int CIRCLE() { return dp(52); }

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
        blp.leftMargin = dp(6);
        box.setLayoutParams(blp);
        box.addView(ib); box.addView(lab);

        switch (kind) {
            case "audio": audioBtn = ib; break;
            case "network": netBtn = ib; break;
            case "tailscale": tsBtn = ib; break;
            case "speed": speedBtn = ib; break;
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
                ViewGroup.LayoutParams.WRAP_CONTENT, CIRCLE());
        lp.leftMargin = dp(6);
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
                case "reboot": doReboot(); break;
                case "files": toggleFileServer(); break;
                case "settings": startActivity(new Intent(Settings.ACTION_SETTINGS)); break;
            }
        } catch (Exception e) { toast("Can't open " + kind); }
    }

    // Graphs / Flight Radar — launched from the app row. cam==null => rooms graphs.
    private void openGraphs(String cam) {
        Intent gi = new Intent(this, GraphsActivity.class);
        if (cam != null) gi.putExtra(GraphsActivity.EXTRA_CAMERA, cam);
        gi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(gi);
    }

    // A normal app can't reboot silently; open the system power menu via the
    // accessibility service (user taps Restart). Fall back to guiding the user.
    private void doReboot() {
        HomeOverrideService s = HomeOverrideService.instance;
        if (s != null && s.openPowerDialog()) return;
        toast("Για επανεκκίνηση, ενεργοποίησε την υπηρεσία προσβασιμότητας στις Ρυθμίσεις.");
        try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception ignored) { }
    }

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

    private View buildWeather() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundResource(R.drawable.glass_card);
        c.setPadding(dp(20), dp(16), dp(20), dp(16));

        // top row: temperature (left) + rain dot graph (right, aligned to the top)
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout wtop = new LinearLayout(this);
        wtop.setOrientation(LinearLayout.HORIZONTAL);
        wtop.setGravity(Gravity.CENTER_VERTICAL);
        wIcon = new ImageView(this);
        wIcon.setImageResource(R.drawable.ic_w_cloud);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(50), dp(50));
        il.rightMargin = dp(12);
        wtop.addView(wIcon, il);
        LinearLayout wt = new LinearLayout(this); wt.setOrientation(LinearLayout.VERTICAL);
        // temperature row: big current temp + daily min/max in parentheses beside it.
        // The range has a reserved placeholder so filling it in never shifts the layout.
        LinearLayout trow = new LinearLayout(this);
        trow.setOrientation(LinearLayout.HORIZONTAL);
        trow.setGravity(Gravity.BOTTOM);
        trow.addView(wTemp = text("–°", 36, "#EDF0F4", true));
        wRange = text("(–° / –°)", 15, "#9FB2C6", false);
        wRange.setSingleLine(true);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.leftMargin = dp(8); trlp.bottomMargin = dp(6);
        trow.addView(wRange, trlp);
        wt.addView(trow);
        wt.addView(wCond = text("Φόρτωση…", 14, "#AEB8C6", false));
        wt.addView(wPlace = text("Χωραφάκια · Αεροδρόμιο Χανίων", 11, "#7C8798", false));
        wtop.addView(wt);
        topRow.addView(wtop, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(text("Βροχή", 11, "#7C8798", false));
        rainStrip = new RainStrip(this);
        LinearLayout.LayoutParams rslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rslp.topMargin = dp(4);
        rainStrip.setLayoutParams(rslp);
        right.addView(rainStrip);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rightLp.leftMargin = dp(16);
        topRow.addView(right, rightLp);
        c.addView(topRow);

        // stat chips span the FULL card width below (so they aren't cropped)
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(12);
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

    private TextView roomStatusTv;

    private View buildRoomsCol() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        roomStatusTv = null;   // no header/status — tiles start at the top
        roomsGrid = new LinearLayout(this);
        roomsGrid.setOrientation(LinearLayout.VERTICAL);
        c.addView(roomsGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        t.addView(circleBadge(dp(26), tint, R.drawable.ic_temp));
        TextView nameTv = text(room.name, 14, "#9BA7B6", true);
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(4);
        nameTv.setLayoutParams(nlp);
        t.addView(nameTv);

        LinearLayout tr = new LinearLayout(this);
        tr.setOrientation(LinearLayout.HORIZONTAL);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = dp(2);
        tr.setLayoutParams(trlp);
        tr.addView(text(room.ok ? room.temp : "–", 20, "#ECEFF3", true));
        TextView h = text("Υγρασία " + room.hum, 14, "#6FC0E6", false);
        h.setSingleLine(true);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.leftMargin = dp(10);
        h.setLayoutParams(hlp);
        tr.addView(h);
        t.addView(tr);

        t.setFocusable(false); t.setClickable(false);
        t.setBackgroundResource(R.drawable.room_tile_bg);
        t.setPadding(dp(14), dp(9), dp(14), dp(9));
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
        appRow.addView(virtualTile(R.drawable.ic_chart, "Γραφήματα", () -> openGraphs(null)));
        appRow.addView(virtualTile(R.drawable.ic_airplane, "Πτήσεις", () -> openGraphs("camera.chania_flight")));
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
        moveEnterMs = SystemClock.uptimeMillis();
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
        if (i < 0 || j < 0 || j >= order.size()) return;
        order.remove(i); order.add(j, pkg);
        Prefs.saveOrder(this, order);
        rebuildAppRow();
    }

    private static final int ICON = 62, RING = 78;

    private final java.util.Map<String, android.graphics.Bitmap> iconCache = new java.util.HashMap<>();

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
        if (moving) {
            cell.setSelected(true);
            cell.setTranslationY(-dp(10));
            cell.setAlpha(0.9f);
        }
        cell.setOnClickListener(v -> {
            if (movingPkg != null) {
                if (SystemClock.uptimeMillis() - moveEnterMs < MOVE_GUARD_MS) return; // swallow release-click
                exitMove();
            } else launchApp((AppItem) v.getTag());
        });
        cell.setOnLongClickListener(v -> {
            if (movingPkg == null) enterMove(a.pkg);
            else if (SystemClock.uptimeMillis() - moveEnterMs >= MOVE_GUARD_MS) exitMove();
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
                    if (SystemClock.uptimeMillis() - moveEnterMs < MOVE_GUARD_MS) return true; // swallow repeat/release
                    exitMove(); return true;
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

    // A built-in action shown as an app tile (Graphs, Flight Radar): a vector glyph
    // centered on a tinted disc, with the same focus ring and label as app tiles.
    private View virtualTile(int iconRes, String label, final Runnable onClick) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);

        final android.widget.FrameLayout ring = new android.widget.FrameLayout(this);
        ring.setBackgroundResource(R.drawable.circle_focus);
        int rp = (RING - ICON) / 2;
        ring.setPadding(dp(rp), dp(rp), dp(rp), dp(rp));

        android.widget.FrameLayout circ = new android.widget.FrameLayout(this);
        GradientDrawable og = new GradientDrawable();
        og.setShape(GradientDrawable.OVAL);
        og.setColor(Color.parseColor("#22334B"));
        circ.setBackground(og);
        circ.setClipToOutline(true);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setColorFilter(Color.parseColor("#DCE6F2"));
        int ip = dp(16);
        icon.setPadding(ip, ip, ip, ip);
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
        cell.setOnClickListener(v -> onClick.run());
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
                    wRange.setText("(" + Math.round(w.lo) + "° / " + Math.round(w.hi) + "°)");
                    wCond.setText(Weather.label(w.code) + " · αίσθηση " + Math.round(w.tempNow) + "°");
                    wRain.setText(String.format(Locale.US, "%.1f mm", w.rainMm));
                    wWind.setText(Math.round(w.windKmh) + " χλμ/ώ " + w.windDir());
                    wGust.setText(Math.round(w.gustKmh) + " χλμ/ώ");
                    if (rainStrip != null) rainStrip.setData(w);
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

    private void updateStatus() {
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
        Accessibility.ensureIfNeeded(this);
        ensureTailscale();
        updateWatchTimes();
        startLoops();
    }

    private void updateWatchTimes() {
        if (watchTv == null) return;
        if (!Prefs.watchTimer(this)) { watchTv.setVisibility(View.GONE); return; }
        long total = Prefs.watchToday(this, "disney") + Prefs.watchToday(this, "youtube");
        watchTv.setVisibility(View.VISIBLE);
        watchTv.setText("Disney&Youtube: " + fmtWatch(total));
    }

    private String fmtWatch(long sec) {
        long h = sec / 3600, m = (sec % 3600) / 60;
        if (h > 0) return h + "ω " + m + "λ";
        if (m > 0) return m + "λ";
        return "0λ";
    }

    private long lastTsNudge = 0L;

    private void ensureTailscale() {
        try {
            if (getPackageManager().getLaunchIntentForPackage("com.tailscale.ipn") == null) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastTsNudge < 20000L) return;
            lastTsNudge = now;
            Intent i = new Intent("com.tailscale.ipn.CONNECT_VPN");
            i.setClassName("com.tailscale.ipn", "com.tailscale.ipn.IPNReceiver");
            sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    @Override protected void onPause() {
        super.onPause();
        stopLoops();
    }

    private void startLoops() {
        stopLoops();
        clockTick.run();
        statusLoop.run();
        roomLoop.run();
        weatherLoop.run();
        registerNetCb();
    }

    // React the instant the connection changes, instead of waiting for the 10s poll.
    private void registerNetCb() {
        if (netCb != null) return;
        try {
            final ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { ui.post(() -> updateStatus()); }
                @Override public void onLost(Network n) { ui.post(() -> updateStatus()); }
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { ui.post(() -> updateStatus()); }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Throwable t) { netCb = null; }
    }

    private void unregisterNetCb() {
        if (netCb == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) cm.unregisterNetworkCallback(netCb);
        } catch (Throwable ignored) { }
        netCb = null;
    }

    private void stopLoops() {
        unregisterNetCb();
        ui.removeCallbacks(clockTick);
        ui.removeCallbacks(statusLoop);
        ui.removeCallbacks(roomLoop);
        ui.removeCallbacks(weatherLoop);
    }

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
        for (String pkg : Prefs.order(this)) {
            AppItem a = byPkg.remove(pkg);
            if (a != null) v.add(a);
        }
        v.addAll(byPkg.values());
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
