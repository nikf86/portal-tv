package com.nik.tvlauncher;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/**
 * Restart / keep alive the system's Wireless Debugging (ADB over Wi-Fi) service.
 *
 * This works WITHOUT root because the launcher holds WRITE_SECURE_SETTINGS
 * (granted once over adb: pm grant com.nik.tvlauncher android.permission.WRITE_SECURE_SETTINGS).
 * It writes the same Settings.Global keys the Android framework itself uses
 * (AdbDebuggingManager -> Settings.Global.ADB_WIFI_ENABLED). This is the exact
 * mechanism apps like KeepADB / DevSwitch use to toggle wireless debugging.
 *
 * NOTE: when wireless debugging restarts, the advertised connect port changes,
 * so the workstation must reconnect (adb connect ip:newport); if the key is no
 * longer trusted it must pair again. Re-asserting on boot fixes the common case
 * where the box drops wireless debugging after a reboot / Wi-Fi reconnect.
 */
public final class AdbTools {

    // Hidden Settings.Global keys (stable across versions; not in the public SDK constants).
    private static final String ADB_ENABLED = "adb_enabled";          // Settings.Global.ADB_ENABLED
    private static final String ADB_WIFI_ENABLED = "adb_wifi_enabled"; // Settings.Global.ADB_WIFI_ENABLED

    private AdbTools() {}

    /** @return true if we can write secure settings (permission granted). */
    public static boolean hasPermission(Context ctx) {
        try {
            // A harmless read is always allowed; the real test is a write, so probe a write-back.
            ContentResolver cr = ctx.getContentResolver();
            int v = Settings.Global.getInt(cr, ADB_ENABLED, 0);
            Settings.Global.putInt(cr, ADB_ENABLED, v); // no-op write; throws SecurityException if not granted
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean wifiDebugOn(Context ctx) {
        try { return Settings.Global.getInt(ctx.getContentResolver(), ADB_WIFI_ENABLED, 0) == 1; }
        catch (Throwable t) { return false; }
    }

    /** Make sure plain adb + wireless debugging are both enabled. Safe to call on boot. */
    public static boolean ensureOn(Context ctx) {
        try {
            ContentResolver cr = ctx.getContentResolver();
            Settings.Global.putInt(cr, ADB_ENABLED, 1);
            Settings.Global.putInt(cr, ADB_WIFI_ENABLED, 1);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Restart wireless debugging: turn it off, wait, turn it back on. This re-binds
     * the adbd wireless listener and is the remote-less fix for "adb connect refused
     * on the advertised port". Result is reported via the callback on the main thread.
     */
    public static void restart(final Context ctx, final Runnable onDone, final Runnable onFail) {
        final ContentResolver cr = ctx.getContentResolver();
        try {
            Settings.Global.putInt(cr, ADB_ENABLED, 1);
            Settings.Global.putInt(cr, ADB_WIFI_ENABLED, 0); // stop the wireless listener
        } catch (Throwable t) {
            if (onFail != null) onFail.run();
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            public void run() {
                try {
                    Settings.Global.putInt(cr, ADB_WIFI_ENABLED, 1); // start it again (new port)
                    if (onDone != null) onDone.run();
                } catch (Throwable t) {
                    if (onFail != null) onFail.run();
                }
            }
        }, 1800);
    }
}
