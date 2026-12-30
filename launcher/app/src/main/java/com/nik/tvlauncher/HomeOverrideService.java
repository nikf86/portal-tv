package com.nik.tvlauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

/**
 * One accessibility service, two optional jobs (each gated by its own toggle in Setup):
 *
 *  1. Home-button override — Google TV pins its own launcher as the system Home, so a custom
 *     launcher can't be set as default. Instead of disabling the stock launcher (brick risk),
 *     this watches for it coming to the foreground and brings My Launcher to the front. Fully
 *     reversible: toggle it off, or disable the service in Settings -> Accessibility.
 *
 *  2. Watch-time tracking — accumulates how long Disney+ and YouTube are in the foreground and
 *     saves a per-app daily total (resets at local midnight). The launcher reads and displays it.
 *     No overlay, so it is immune to DRM/secure-surface issues and never shows over playback.
 */
public class HomeOverrideService extends AccessibilityService {

    // Stock launcher packages to redirect away from (job 1).
    private static final String[] STOCK = {
        "com.google.android.tvlauncher",
        "com.google.android.apps.tv.launcherx",
        "com.google.android.leanbacklauncher",
        "com.android.tv.settings"
    };

    private long lastRedirect = 0L;

    // Watch-time accumulation (job 2).
    private String curApp = null;          // "disney" | "youtube" | null
    private long lastFlush = 0L;           // elapsedRealtime of the last time we banked seconds
    private final Handler h = new Handler(Looper.getMainLooper());

    /** Map a package to our short app key, or null if it isn't a tracked watch app. */
    private static String watchKey(String p) {
        if (p == null) return null;
        if (p.equals("com.disney.disneyplus")) return "disney";
        if (p.equals("com.google.android.youtube.tv")
                || p.equals("com.google.android.apps.youtube.tv")
                || p.equals("com.google.android.youtube")) return "youtube";
        return null;
    }

    // Bank accumulated time every 20s so long sessions survive the service being killed.
    private final Runnable flushTick = new Runnable() {
        @Override public void run() {
            if (curApp != null) { flush(); h.postDelayed(this, 20000L); }
        }
    };

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;

        CharSequence pkg = event.getPackageName();
        if (pkg == null) return;
        String p = pkg.toString();

        // ---- job 2: watch-time accumulation ----
        if (Prefs.watchTimer(this)) {
            String key = watchKey(p);
            if (key != null) {
                if (curApp == null) { startSession(key); }
                else if (!curApp.equals(key)) { flushAndClear(); startSession(key); }
                // same app (browse<->video, player sub-windows): keep accumulating, ignore
            } else if (!isTransient(p)) {
                flushAndClear();   // genuinely switched to another app or the launcher
            }
            // transient/system windows: ignore, so playback doesn't end the session
        } else {
            flushAndClear();
        }

        // ---- job 1: home override ----
        if (!Prefs.homeOverride(this)) return;
        if (getPackageName().equals(p)) return;
        boolean stock = false;
        for (String s : STOCK) if (s.equals(p)) { stock = true; break; }
        if (!stock) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastRedirect < 1200L) return;
        lastRedirect = now;
        launchSelf();
    }

    private void startSession(String key) {
        curApp = key;
        lastFlush = SystemClock.elapsedRealtime();
        h.removeCallbacks(flushTick);
        h.postDelayed(flushTick, 20000L);
    }

    private void flush() {
        if (curApp == null) return;
        long now = SystemClock.elapsedRealtime();
        long add = (now - lastFlush) / 1000L;
        if (add > 0) { Prefs.watchAdd(this, curApp, add); lastFlush = now; }
    }

    private void flushAndClear() {
        flush();
        curApp = null;
        h.removeCallbacks(flushTick);
    }

    /** Windows that pop up over a watch app during playback and must NOT end the session. */
    private boolean isTransient(String p) {
        return p.equals(getPackageName())
                || p.equals("com.android.systemui")
                || p.equals("android")
                || p.contains("inputmethod");
    }

    private void launchSelf() {
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        flushAndClear();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        flushAndClear();
        super.onDestroy();
    }
}
