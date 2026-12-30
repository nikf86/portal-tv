package com.nik.tvlauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.text.TextUtils;

/**
 * Check and (when permitted) flip our own accessibility service on/off.
 *
 * A normal app cannot enable an accessibility service — only the user via Settings can, OR an app
 * holding WRITE_SECURE_SETTINGS. That permission can't be requested at runtime, but it can be
 * granted once over adb:
 *     adb shell pm grant com.nik.tvlauncher android.permission.WRITE_SECURE_SETTINGS
 * The grant survives "install -r" updates (it's only lost on a full uninstall). Once granted, the
 * launcher re-enables its service automatically after every install, so no adb is needed again.
 */
public class Accessibility {

    public static ComponentName component(Context c) {
        return new ComponentName(c.getApplicationContext(), HomeOverrideService.class);
    }

    public static boolean hasWriteSecure(Context c) {
        return c.checkCallingOrSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isEnabled(Context c) {
        String flat = component(c).flattenToString();
        String enabled = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) return false;
        for (String s : enabled.split(":")) {
            if (s != null && s.equalsIgnoreCase(flat)) return true;
        }
        return false;
    }

    /** Turn the service on. Returns true if it is now enabled (needs WRITE_SECURE_SETTINGS). */
    public static boolean enable(Context c) {
        if (isEnabled(c)) return true;
        if (!hasWriteSecure(c)) return false;
        try {
            String flat = component(c).flattenToString();
            String cur = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String next = TextUtils.isEmpty(cur) ? flat : cur + ":" + flat;
            Settings.Secure.putString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            Settings.Secure.putInt(c.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Turn the service off. Returns true on success (needs WRITE_SECURE_SETTINGS). */
    public static boolean disable(Context c) {
        if (!hasWriteSecure(c)) return false;
        try {
            String flat = component(c).flattenToString();
            String cur = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            StringBuilder sb = new StringBuilder();
            if (!TextUtils.isEmpty(cur)) {
                for (String s : cur.split(":")) {
                    if (s == null || s.isEmpty() || s.equalsIgnoreCase(flat)) continue;
                    if (sb.length() > 0) sb.append(':');
                    sb.append(s);
                }
            }
            Settings.Secure.putString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, sb.toString());
            if (sb.length() == 0) Settings.Secure.putInt(c.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Self-heal: if a feature needs the service and we may enable it, do so silently. */
    public static void ensureIfNeeded(Context c) {
        if (isEnabled(c)) return;
        if (!hasWriteSecure(c)) return;
        if (Prefs.watchTimer(c) || Prefs.homeOverride(c)) enable(c);
    }
}
