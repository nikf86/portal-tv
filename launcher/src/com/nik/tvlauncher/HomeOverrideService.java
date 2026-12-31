package com.nik.tvlauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

public class HomeOverrideService extends AccessibilityService {

    // Packages that count as "you left to another app" (used for watch-time flushing).
    private static final String[] STOCK = {
        "com.google.android.tvlauncher",
        "com.google.android.apps.tv.launcherx",
        "com.google.android.leanbacklauncher",
        "com.android.tv.settings"
    };

    // Packages the Home override redirects AWAY from (back to this launcher).
    // Only real stock launchers — NOT Settings, or opening Settings would be pulled
    // back to the launcher and appear to close instantly.
    private static final String[] REDIRECT = {
        "com.google.android.tvlauncher",
        "com.google.android.apps.tv.launcherx",
        "com.google.android.leanbacklauncher"
    };

    private long lastRedirect = 0L;

    private String curApp = null;
    private long lastFlush = 0L;
    private final Handler h = new Handler(Looper.getMainLooper());

    private WindowManager wm;
    private TextView overlayTv;
    private boolean overlayShown = false;

    private java.util.Set<String> launchables;

    private static String watchKey(String p) {
        if (p == null) return null;
        if (p.equals("com.disney.disneyplus")) return "disney";
        if (p.equals("com.google.android.youtube.tv")
                || p.equals("com.google.android.apps.youtube.tv")
                || p.equals("com.google.android.youtube")) return "youtube";
        return null;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            pollForeground();
            if (curApp != null) flush();
            if (overlayShown) updateOverlayText();
            if (Prefs.watchTimer(HomeOverrideService.this) || overlayShown)
                h.postDelayed(this, 15000L);
        }
    };

    private void pollForeground() {
        if (!Prefs.watchTimer(this)) return;
        try {
            android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return;
            CharSequence pkg = root.getPackageName();
            try { root.recycle(); } catch (Throwable ignored) {}
            if (pkg == null) return;
            String p = pkg.toString();
            String key = watchKey(p);
            if (key != null) {
                if (curApp == null) startSession(key);
                else if (!curApp.equals(key)) { flushAndClear(); startSession(key); }
            } else if (curApp != null && leavingToOtherApp(p)) {
                flushAndClear();
            }
        } catch (Throwable ignored) {
        }
    }

    // Live handle so MainActivity can ask the service to open the system power menu
    // (a normal app cannot reboot silently; the accessibility service can open the
    // power dialog, where the user taps Restart).
    public static HomeOverrideService instance;

    public boolean openPowerDialog() {
        try { return performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); }
        catch (Throwable t) { return false; }
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        buildLaunchables();
        h.removeCallbacks(tick);
        h.post(tick);
        if (SystemClock.uptimeMillis() < 60000L)
            h.postDelayed(new Runnable() { public void run() { launchSelf(); } }, 2500L);
    }

    private void buildLaunchables() {
        java.util.Set<String> set = new java.util.HashSet<>();
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            String[] cats = {Intent.CATEGORY_LAUNCHER, "android.intent.category.LEANBACK_LAUNCHER"};
            for (String cat : cats) {
                Intent in = new Intent(Intent.ACTION_MAIN);
                in.addCategory(cat);
                for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(in, 0))
                    if (ri.activityInfo != null) set.add(ri.activityInfo.packageName);
            }
        } catch (Throwable ignored) {
        }
        launchables = set;
    }

    private boolean isStock(String p) {
        for (String s : STOCK) if (s.equals(p)) return true;
        return false;
    }

    private boolean isLaunchable(String p) {
        if (launchables == null) buildLaunchables();
        return launchables != null && launchables.contains(p);
    }

    private boolean leavingToOtherApp(String p) {
        if (p.equals("com.android.systemui") || p.equals("android") || p.contains("inputmethod"))
            return false;
        if (p.equals(getPackageName())) return true;
        if (isStock(p)) return true;
        return isLaunchable(p);
    }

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
            } else if (leavingToOtherApp(p)) {
                flushAndClear();
            }
        } else {
            flushAndClear();
        }

        updateOverlayFor(p);

        if (getPackageName().equals(p)) return;

        if (!Prefs.homeOverride(this)) return;
        boolean redirect = false;
        for (String s : REDIRECT) if (s.equals(p)) { redirect = true; break; }
        if (!redirect) return;
        doRedirect();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null || !Prefs.homeOverride(this)) return false;
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) return false;
        if (event.getAction() == KeyEvent.ACTION_UP) {
            boolean longPress = (event.getEventTime() - event.getDownTime()) >= 500L;
            if (!longPress) {
                // Consume HOME and go STRAIGHT to our launcher. Do NOT call
                // GLOBAL_ACTION_HOME first: that launches the stock launcher and
                // causes the visible flash before we switch. Consuming the key
                // stops the system from launching stock at all.
                launchSelf();
                return true;
            }
        }
        return false;
    }

    private void doRedirect() {
        long now = SystemClock.uptimeMillis();
        if (now - lastRedirect < 1200L) return;
        lastRedirect = now;
        launchSelf();
    }

    private void startSession(String key) {
        curApp = key;
        lastFlush = SystemClock.elapsedRealtime();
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
    }

    private boolean isTransient(String p) {
        return p.equals(getPackageName())
                || p.equals("com.android.systemui")
                || p.equals("android")
                || p.contains("inputmethod");
    }

    private void updateOverlayFor(String p) {
        if (!Prefs.watchOverlay(this)) { hideOverlay(); return; }
        if (getPackageName().equals(p)) { hideOverlay(); return; }
        if (isTransient(p)) return;
        showOverlay();
    }

    private void showOverlay() {
        if (overlayShown) { updateOverlayText(); return; }
        if (wm == null) return;
        try {
            overlayTv = new TextView(this);
            overlayTv.setTextColor(Color.parseColor("#F2F5F8"));
            overlayTv.setTextSize(12);
            int padH = dp(10), padV = dp(5);
            overlayTv.setPadding(padH, padV, padH, padV);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#A6000000"));
            bg.setCornerRadius(dp(9));
            overlayTv.setBackground(bg);
            overlayTv.setAlpha(0.9f);

            int type = (Build.VERSION.SDK_INT >= 22)
                    ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    : WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.x = dp(24);
            lp.y = dp(16);

            updateOverlayText();
            wm.addView(overlayTv, lp);
            overlayShown = true;
        } catch (Throwable t) {
            overlayShown = false;
            overlayTv = null;
        }
    }

    private void updateOverlayText() {
        if (overlayTv == null) return;
        long total = Prefs.watchToday(this, "disney") + Prefs.watchToday(this, "youtube");
        overlayTv.setText("Disney&Youtube: " + Prefs.fmtWatch(total));
    }

    private void hideOverlay() {
        if (!overlayShown) return;
        overlayShown = false;
        try {
            if (wm != null && overlayTv != null) wm.removeView(overlayTv);
        } catch (Throwable ignored) {
        }
        overlayTv = null;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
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
        if (instance == this) instance = null;
        flushAndClear();
        hideOverlay();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        flushAndClear();
        hideOverlay();
        super.onDestroy();
    }
}
