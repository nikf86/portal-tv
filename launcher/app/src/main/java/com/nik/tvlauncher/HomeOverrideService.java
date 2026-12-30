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

import java.util.Locale;

/**
 * One accessibility service, two optional jobs (each gated by its own toggle in Setup):
 *
 *  1. Home-button override — Google TV pins its own launcher as the system Home, so a custom
 *     launcher can't be set as default. Instead of disabling the stock launcher (brick risk),
 *     this watches for it coming to the foreground and brings My Launcher to the front. Fully
 *     reversible: toggle it off, or disable the service in Settings -> Accessibility.
 *
 *  2. Watch stopwatch — while Disney+ or YouTube is in the foreground, shows a small, non-intrusive
 *     count-up timer (elapsed time) pinned to the bottom-right corner. It uses an accessibility
 *     overlay, so it needs no "draw over other apps" permission. It appears when the app comes to
 *     the front and disappears (resetting) when you leave it.
 */
public class HomeOverrideService extends AccessibilityService {

    // Stock launcher packages to redirect away from (job 1).
    private static final String[] STOCK = {
        "com.google.android.tvlauncher",        // Google TV launcher
        "com.google.android.apps.tv.launcherx", // newer Google TV launcher
        "com.google.android.leanbacklauncher",  // classic Android TV launcher
        "com.android.tv.settings"               // FallbackHome
    };

    // Apps that get the watch stopwatch (job 2).
    private static final String[] WATCH_APPS = {
        "com.disney.disneyplus",                // Disney+
        "com.google.android.youtube.tv",        // YouTube for Android TV
        "com.google.android.apps.youtube.tv",   // YouTube (alt)
        "com.google.android.youtube"            // YouTube (phone/other)
    };

    private long lastRedirect = 0L;

    private WindowManager wm;
    private View overlay;
    private TextView clockTv;
    private boolean timerShowing = false;
    private long watchStart = 0L;
    private String watchPkg = null;   // which watch app the running clock belongs to
    private final Handler h = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!timerShowing) return;
            long sec = (SystemClock.elapsedRealtime() - watchStart) / 1000L;
            if (clockTv != null) clockTv.setText(fmt(sec));
            h.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;

        CharSequence pkg = event.getPackageName();
        if (pkg == null) return;
        String p = pkg.toString();

        // ---- job 2: watch stopwatch ----
        // The clock belongs to the whole app session: it starts when you ENTER Disney+/YouTube
        // and keeps running across browse<->video navigation. It only resets when you leave to
        // a different app. Transient/system windows (volume bar, system UI, IME, our own overlay)
        // are ignored so playback doesn't hide or reset it.
        if (Prefs.watchTimer(this)) {
            if (contains(WATCH_APPS, p)) {
                if (watchPkg == null || !watchPkg.equals(p)) {   // fresh session for this app
                    watchPkg = p;
                    watchStart = SystemClock.elapsedRealtime();
                }
                showTimer();                                     // ensure overlay; does not reset
            } else if (!isTransient(p)) {
                watchPkg = null;
                hideTimer();
            }
        } else {
            watchPkg = null;
            hideTimer();
        }

        // ---- job 1: home override ----
        if (!Prefs.homeOverride(this)) return;
        if (getPackageName().equals(p)) return;          // never redirect our own windows
        if (!contains(STOCK, p)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastRedirect < 1200L) return;          // debounce
        lastRedirect = now;
        launchSelf();
    }

    // ----- stopwatch overlay -----

    private void showTimer() {
        if (timerShowing || wm == null) return;
        try {
            clockTv = new TextView(this);
            clockTv.setTextColor(Color.parseColor("#F2F5F8"));
            clockTv.setTextSize(13);
            clockTv.setTypeface(android.graphics.Typeface.MONOSPACE);
            int padH = dp(10), padV = dp(5);
            clockTv.setPadding(padH, padV, padH, padV);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#99000000"));   // ~60% black, non-intrusive
            bg.setCornerRadius(dp(8));
            clockTv.setBackground(bg);
            clockTv.setAlpha(0.85f);
            clockTv.setText(fmt(0));
            overlay = clockTv;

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
            lp.gravity = Gravity.BOTTOM | Gravity.END;
            lp.x = dp(28);
            lp.y = dp(24);

            wm.addView(overlay, lp);
            timerShowing = true;
            // watchStart is owned by the session logic in onAccessibilityEvent, not reset here.
            h.removeCallbacks(tick);
            h.post(tick);
        } catch (Throwable t) {
            timerShowing = false;
            overlay = null;
            clockTv = null;
        }
    }

    private void hideTimer() {
        if (!timerShowing) return;
        timerShowing = false;
        h.removeCallbacks(tick);
        try {
            if (wm != null && overlay != null) wm.removeView(overlay);
        } catch (Throwable ignored) {
        }
        overlay = null;
        clockTv = null;
    }

    private String fmt(long sec) {
        long hh = sec / 3600, mm = (sec % 3600) / 60, ss = sec % 60;
        return (hh > 0)
                ? String.format(Locale.US, "%d:%02d:%02d", hh, mm, ss)
                : String.format(Locale.US, "%d:%02d", mm, ss);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static boolean contains(String[] arr, String p) {
        for (String s : arr) if (s.equals(p)) return true;
        return false;
    }

    /** Windows that pop up over a watch app during playback and must NOT hide/reset the clock. */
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
        hideTimer();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        hideTimer();
        super.onDestroy();
    }
}
