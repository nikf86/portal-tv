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
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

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

    private WindowManager wm;
    private TextView overlayTv;
    private boolean overlayShown = false;

    private View maskView;
    private boolean maskShown = false;
    private final Runnable hideMaskRun = new Runnable() { public void run() { hideMask(); } };

    private static HomeOverrideService inst;
    public static void launcherDrawn() {
        HomeOverrideService s = inst;
        if (s != null) s.h.post(s.hideMaskRun);
    }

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

    @Override
    protected void onServiceConnected() {
        inst = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        buildLaunchables();
        h.removeCallbacks(tick);
        h.post(tick);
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
        boolean stock = false;
        for (String s : STOCK) if (s.equals(p)) { stock = true; break; }
        if (!stock) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastRedirect < 1200L) return;
        lastRedirect = now;
        showMask();
        launchSelf();
    }

    private void showMask() {
        if (maskShown || wm == null) return;
        try {
            maskView = new View(this);
            maskView.setBackgroundResource(R.drawable.wallpaper);
            int type = (Build.VERSION.SDK_INT >= 22)
                    ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    : WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            wm.addView(maskView, lp);
            maskShown = true;
            h.removeCallbacks(hideMaskRun);
            h.postDelayed(hideMaskRun, 3000L);
        } catch (Throwable t) {
            maskShown = false;
            maskView = null;
        }
    }

    private void hideMask() {
        h.removeCallbacks(hideMaskRun);
        if (!maskShown) return;
        maskShown = false;
        final View v = maskView;
        maskView = null;
        if (wm == null || v == null) return;
        try {
            v.animate().alpha(0f).setDuration(280).withEndAction(
                    () -> { try { wm.removeView(v); } catch (Throwable ignored) { } }).start();
        } catch (Throwable t) {
            try { wm.removeView(v); } catch (Throwable ignored) { }
        }
    }

    private void removeMaskNow() {
        h.removeCallbacks(hideMaskRun);
        maskShown = false;
        try { if (wm != null && maskView != null) wm.removeView(maskView); } catch (Throwable ignored) { }
        maskView = null;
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
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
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
        hideOverlay();
        removeMaskNow();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (inst == this) inst = null;
        flushAndClear();
        hideOverlay();
        removeMaskNow();
        super.onDestroy();
    }
}
