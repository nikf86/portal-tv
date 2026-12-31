package com.nik.tvlauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        // Re-enable adb + wireless debugging after a reboot (the box often drops it).
        // No-op if WRITE_SECURE_SETTINGS was never granted.
        try { AdbTools.ensureOn(ctx); } catch (Throwable ignored) { }
        try {
            Intent i = new Intent(ctx, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            ctx.startActivity(i);
        } catch (Throwable ignored) { }
    }
}
