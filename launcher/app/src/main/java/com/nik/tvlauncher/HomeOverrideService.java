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

    private java.util.Set<String> launchables;

    static final String SYNO_PKG = "com.synology.projectkailash";
    private static volatile long synoReqAt = 0L;
    public static void requestSynoOpen() { synoReqAt = SystemClock.elapsedRealtime(); }
    private boolean synoNavActive = false;
    private long synoNavDeadline = 0L;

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

        maybeStartSynoNav(p);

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

    private void maybeStartSynoNav(String p) {
        if (!SYNO_PKG.equals(p)) return;
        if (synoReqAt == 0L) return;
        if (SystemClock.elapsedRealtime() - synoReqAt > 30000L) { synoReqAt = 0L; return; }
        if (synoNavActive) return;
        synoReqAt = 0L;
        synoNavActive = true;
        synoNavDeadline = SystemClock.elapsedRealtime() + 20000L;
        h.removeCallbacks(synoNav);
        h.postDelayed(synoNav, 1200L);
    }

    private final Runnable synoNav = new Runnable() {
        @Override public void run() {
            if (!synoNavActive) return;
            if (SystemClock.elapsedRealtime() > synoNavDeadline) { synoNavActive = false; return; }
            android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) { h.postDelayed(this, 700L); return; }
            String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
            if (!SYNO_PKG.equals(pkg)) { recycle(root); synoNavActive = false; return; }
            try {
                if (present(root, "Shared by")) { synoNavActive = false; recycle(root); return; }
                if (present(root, "Shared With")) clickByText(root, "Family");
                else if (!clickByText(root, "Sharing")) focusByText(root, "Sharing");
            } catch (Throwable ignored) { }
            recycle(root);
            h.postDelayed(this, 900L);
        }
    };

    private static void recycle(android.view.accessibility.AccessibilityNodeInfo n) {
        try { if (n != null) n.recycle(); } catch (Throwable ignored) { }
    }

    private boolean present(android.view.accessibility.AccessibilityNodeInfo root, String s) {
        java.util.List<android.view.accessibility.AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByText(s);
        boolean found = l != null && !l.isEmpty();
        if (l != null) for (android.view.accessibility.AccessibilityNodeInfo n : l) recycle(n);
        return found;
    }

    private boolean clickByText(android.view.accessibility.AccessibilityNodeInfo root, String s) {
        java.util.List<android.view.accessibility.AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByText(s);
        boolean clicked = false;
        if (l != null)
            for (android.view.accessibility.AccessibilityNodeInfo n : l) {
                if (!clicked) clicked = clickSelfOrAncestor(n);
                else recycle(n);
            }
        return clicked;
    }

    private boolean clickSelfOrAncestor(android.view.accessibility.AccessibilityNodeInfo node) {
        android.view.accessibility.AccessibilityNodeInfo t = node;
        for (int i = 0; i < 6 && t != null; i++) {
            boolean ok = false;
            try { ok = t.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); } catch (Throwable ignored) { }
            android.view.accessibility.AccessibilityNodeInfo par = null;
            try { par = t.getParent(); } catch (Throwable ignored) { }
            recycle(t);
            if (ok) { recycle(par); return true; }
            t = par;
        }
        return false;
    }

    private void focusByText(android.view.accessibility.AccessibilityNodeInfo root, String s) {
        java.util.List<android.view.accessibility.AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByText(s);
        if (l == null) return;
        boolean done = false;
        for (android.view.accessibility.AccessibilityNodeInfo n : l) {
            if (!done) done = focusSelfOrAncestor(n);
            else recycle(n);
        }
    }

    private boolean focusSelfOrAncestor(android.view.accessibility.AccessibilityNodeInfo node) {
        android.view.accessibility.AccessibilityNodeInfo t = node;
        for (int i = 0; i < 6 && t != null; i++) {
            boolean foc = false;
            try { foc = t.isFocusable(); } catch (Throwable ignored) { }
            if (foc) {
                try { t.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS); } catch (Throwable ignored) { }
                try { t.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_FOCUS); } catch (Throwable ignored) { }
                recycle(t);
                return true;
            }
            android.view.accessibility.AccessibilityNodeInfo par = null;
            try { par = t.getParent(); } catch (Throwable ignored) { }
            recycle(t);
            t = par;
        }
        return false;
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
        flushAndClear();
        hideOverlay();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        flushAndClear();
        hideOverlay();
        super.onDestroy();
    }
}
