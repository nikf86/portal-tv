package com.nik.tvlauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

/**
 * Optional Home-button override.
 *
 * Google TV pins its own launcher as the system Home, so setting a custom
 * launcher as default has no effect. Instead of disabling the stock launcher
 * (which risks bricking the box), this service watches for the stock launcher
 * coming to the foreground and, when the user has enabled the override,
 * immediately brings My Launcher to the front. Nothing is disabled, so it is
 * fully reversible: turn the toggle off, or switch the service off in
 * Settings -> Accessibility.
 */
public class HomeOverrideService extends AccessibilityService {

    // Known stock launcher packages to redirect away from.
    private static final String[] STOCK = {
        "com.google.android.tvlauncher",        // Google TV launcher
        "com.google.android.apps.tv.launcherx", // newer Google TV launcher
        "com.google.android.leanbacklauncher",  // classic Android TV launcher
        "com.android.tv.settings"               // FallbackHome
    };

    private long lastRedirect = 0L;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (!Prefs.homeOverride(this)) return;

        CharSequence pkg = event.getPackageName();
        if (pkg == null) return;
        String p = pkg.toString();

        // Never redirect our own windows (avoids a loop).
        if (getPackageName().equals(p)) return;

        boolean isStock = false;
        for (String s : STOCK) {
            if (s.equals(p)) { isStock = true; break; }
        }
        if (!isStock) return;

        // Debounce so we don't fight the system in a tight loop.
        long now = SystemClock.uptimeMillis();
        if (now - lastRedirect < 1200L) return;
        lastRedirect = now;

        launchSelf();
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
}
