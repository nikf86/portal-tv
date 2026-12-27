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

    public static final String DEFAULT_ROOMS =
        "Living=sensor.living_room_temperature,sensor.living_room_humidity\n" +
        "Bedroom=sensor.bedroom_temperature,sensor.bedroom_humidity\n" +
        "Office=sensor.office_temperature,sensor.office_humidity\n" +
        "Kitchen=sensor.kitchen_temperature,sensor.kitchen_humidity";

    public static SharedPreferences get(Context ctx) {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String base(Context c)  { return get(c).getString(K_BASE, ""); }
    public static String token(Context c) { return get(c).getString(K_TOKEN, ""); }
    public static String roomsRaw(Context c) { return get(c).getString(K_ROOMS, DEFAULT_ROOMS); }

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
