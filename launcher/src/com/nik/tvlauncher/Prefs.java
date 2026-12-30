package com.nik.tvlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

public class Prefs {
    public static final String FILE = "tvlauncher";
    public static final String K_BASE = "ha_base";
    public static final String K_TOKEN = "ha_token";
    public static final String K_ROOMS = "ha_rooms";
    public static final String K_HIDDEN = "hidden_apps";
    public static final String K_SHOWN = "shown_apps";   // favorites: packages shown in the rail

    public static boolean hasShown(Context c) { return get(c).contains(K_SHOWN); }
    public static java.util.Set<String> shown(Context c) {
        return new java.util.HashSet<>(get(c).getStringSet(K_SHOWN, new java.util.HashSet<String>()));
    }
    public static void saveShown(Context c, java.util.Set<String> s) {
        get(c).edit().putStringSet(K_SHOWN, new java.util.HashSet<>(s)).apply();
    }

    public static final String K_ORDER = "rail_order";   // explicit rail order (package names, newline-separated)
    public static java.util.List<String> order(Context c) {
        String s = get(c).getString(K_ORDER, "");
        java.util.List<String> out = new java.util.ArrayList<>();
        if (s != null) for (String p : s.split("\n")) { p = p.trim(); if (!p.isEmpty()) out.add(p); }
        return out;
    }
    public static void saveOrder(Context c, java.util.List<String> order) {
        get(c).edit().putString(K_ORDER, android.text.TextUtils.join("\n", order)).apply();
    }
    public static final String K_QUICK = "quick_controls";

    // Label | iconKey(bulb|heat|scene|power) | domain.service | entity_id
    public static final String DEFAULT_QUICK =
        "Φώτα σαλονιού|bulb|homeassistant.toggle|light.living_room\n" +
        "Θέρμανση|heat|homeassistant.toggle|climate.main\n" +
        "Σκηνή ταινίας|scene|scene.turn_on|scene.movie\n" +
        "Όλα κλειστά|power|homeassistant.turn_off|all";

    // Generic template only — real room map lives on the device, not in the repo.
    public static final String DEFAULT_ROOMS =
        "Room 1=sensor.room1_temperature,sensor.room1_humidity\n" +
        "Room 2=sensor.room2_temperature,sensor.room2_humidity\n" +
        "Room 3=sensor.room3_temperature,sensor.room3_humidity\n" +
        "Room 4=sensor.room4_temperature,sensor.room4_humidity";

    public static SharedPreferences get(Context ctx) {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String quickRaw(Context c) { return get(c).getString(K_QUICK, DEFAULT_QUICK); }

    /** Parse quick controls "Label|iconKey|domain.service|entity" -> {label,icon,domain.service,entity}. */
    public static List<String[]> quick(Context c) {
        List<String[]> out = new ArrayList<>();
        for (String raw : quickRaw(c).split("\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            String[] p = line.split("\\|");
            if (p.length < 4) continue;
            out.add(new String[]{p[0].trim(), p[1].trim(), p[2].trim(), p[3].trim()});
            if (out.size() >= 4) break;
        }
        return out;
    }

    // No address baked into the repo/APK — the real HA base is set on the device only.
    public static final String DEFAULT_BASE = "";
    public static String base(Context c)  {
        return get(c).getString(K_BASE, DEFAULT_BASE);
    }

    public static final String K_LITE = "lite_mode";   // low-memory: hide built-in file explorer
    public static boolean lite(Context c) { return get(c).getBoolean(K_LITE, false); }
    public static void setLite(Context c, boolean v) { get(c).edit().putBoolean(K_LITE, v).apply(); }

    // Home-button override: when on, the accessibility service redirects the stock launcher to us.
    public static final String K_HOME_OVERRIDE = "home_override";
    public static boolean homeOverride(Context c) { return get(c).getBoolean(K_HOME_OVERRIDE, false); }
    public static void setHomeOverride(Context c, boolean v) { get(c).edit().putBoolean(K_HOME_OVERRIDE, v).apply(); }

    // Watch-time tracking: accumulate daily foreground time per app; shown in the launcher.
    public static final String K_WATCH_TIMER = "watch_timer";
    public static boolean watchTimer(Context c) { return get(c).getBoolean(K_WATCH_TIMER, true); }
    public static void setWatchTimer(Context c, boolean v) { get(c).edit().putBoolean(K_WATCH_TIMER, v).apply(); }

    /** Today's key, e.g. "wt_20261230_youtube". Rolls over at local midnight by itself. */
    private static String watchKeyFor(String app) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String day = String.format(java.util.Locale.US, "%04d%02d%02d",
                cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH));
        return "wt_" + day + "_" + app;
    }
    public static void watchAdd(Context c, String app, long seconds) {
        if (seconds <= 0) return;
        String k = watchKeyFor(app);
        get(c).edit().putLong(k, get(c).getLong(k, 0L) + seconds).apply();
    }
    public static long watchToday(Context c, String app) {
        return get(c).getLong(watchKeyFor(app), 0L);
    }
    /** Manual reset: zero today's watch totals for both apps. */
    public static void watchReset(Context c) {
        get(c).edit().remove(watchKeyFor("disney")).remove(watchKeyFor("youtube")).apply();
    }
    public static String token(Context c) { return get(c).getString(K_TOKEN, ""); }
    public static String roomsRaw(Context c) {
        String s = get(c).getString(K_ROOMS, DEFAULT_ROOMS);
        return (s == null || s.trim().isEmpty()) ? DEFAULT_ROOMS : s;   // never let an empty save blank the tiles
    }

    public static boolean configured(Context c) {
        return !base(c).trim().isEmpty() && !token(c).trim().isEmpty();
    }

    /** Parse rooms spec lines "Name=tempEntity,humEntity" into String[]{name,temp,hum}. */
    public static List<String[]> rooms(Context c) {
        List<String[]> out = new ArrayList<>();
        for (String raw : roomsRaw(c).split("\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || !line.contains("=")) continue;
            int eq = line.indexOf('=');
            String name = line.substring(0, eq).trim();
            String rest = line.substring(eq + 1).trim();
            String[] ents = rest.split(",");
            String temp = ents.length > 0 ? ents[0].trim() : "";
            String hum = ents.length > 1 ? ents[1].trim() : "";
            if (!name.isEmpty() && !temp.isEmpty()) out.add(new String[]{name, temp, hum});
        }
        return out;
    }
}
