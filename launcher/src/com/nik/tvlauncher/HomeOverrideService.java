package com.nik.tvlauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

public class HomeOverrideService extends AccessibilityService {

    private static final String[] STOCK = {
        "com.google.android.tvlauncher",
        "com.google.android.apps.tv.launcherx",
        "com.google.android.leanbacklauncher",
        "com.android.tv.settings"
    };

    private long lastRedirect = 0L;

    private String curApp = null;
    private long lastFlush = 0L;
    private final Handler h = new Handler(Looper.getMainLooper());

    private static String watchKey(String p) {
        if (p == null) return null;
        if (p.equals("com.disney.disneyplus")) return "disney";
        if (p.equals("com.google.android.youtube.tv")
                || p.equals("com.google.android.apps.youtube.tv")
                || p.equals("com.google.android.youtube")) return "youtube";
        return null;
    }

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

        if (Prefs.watchTimer(this)) {
            String key = watchKey(p);
            if (key != null) {
                if (curApp == null) { startSession(key); }
                else if (!curApp.equals(key)) { flushAndClear(); startSession(key); }
            } else if (!isTransient(p)) {
                flushAndClear();
            }
        } else {
            flushAndClear();
        }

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
