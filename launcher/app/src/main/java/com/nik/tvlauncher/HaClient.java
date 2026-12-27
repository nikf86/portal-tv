package com.nik.tvlauncher;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Reads room temperature/humidity from Home Assistant over Tailscale. */
public class HaClient {

    public static class Room {
        public String name;
        public String temp = "–";   // e.g. "21.4°"
        public String hum = "–";    // e.g. "47%"
        public boolean ok = false;
    }

    /** rooms: each String[] = { displayName, tempEntityId, humidityEntityId }. */
    public static List<Room> fetch(String base, String token, List<String[]> rooms) {
        List<Room> out = new ArrayList<>();
        String b = base == null ? "" : base.trim();
        if (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        final String tk = token == null ? "" : token.trim();
        for (String[] r : rooms) {
            Room room = new Room();
            room.name = r[0];
            String t = readState(b, tk, r[1]);
            String h = r.length > 2 ? readState(b, tk, r[2]) : null;
            if (t != null) {
                room.temp = fmtTemp(t);
                room.ok = true;
            }
            if (h != null) {
                room.hum = fmtHum(h);
            }
            out.add(room);
        }
        return out;
    }

    private static String readState(String base, String token, String entity) {
        if (entity == null || entity.isEmpty()) return null;
        HttpURLConnection c = null;
        try {
            URL u = new URL(base + "/api/states/" + entity);
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(6000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code != 200) {
                String body = "";
                try {
                    java.io.InputStream es = c.getErrorStream();
                    if (es != null) {
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] bb = new byte[512]; int n2; int tot = 0;
                        while ((n2 = es.read(bb)) != -1 && tot < 300) { bo.write(bb, 0, n2); tot += n2; }
                        body = bo.toString("UTF-8");
                    }
                } catch (Exception ignore) {}
                String fp = token.length() >= 12
                        ? token.substring(0, 6) + ".." + token.substring(token.length() - 6) : "short";
                android.util.Log.e("TVL", "http " + code + " len=" + token.length()
                        + " fp=" + fp + " body=" + body);
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            JSONObject o = new JSONObject(sb.toString());
            String st = o.optString("state", "");
            if (st.isEmpty() || st.equals("unknown") || st.equals("unavailable")) return null;
            return st;
        } catch (Exception e) {
            android.util.Log.e("TVL", "err " + entity + " : " + e.getClass().getSimpleName() + " " + e.getMessage());
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Fire a service, e.g. domain="light", service="toggle", entity="light.living". */
    public static boolean callService(String base, String token, String domain, String service, String entity) {
        String b = base == null ? "" : base.trim();
        if (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        HttpURLConnection c = null;
        try {
            URL u = new URL(b + "/api/services/" + domain + "/" + service);
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(6000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Authorization", "Bearer " + (token == null ? "" : token.trim()));
            c.setRequestProperty("Content-Type", "application/json");
            byte[] body = ("{\"entity_id\":\"" + entity + "\"}").getBytes("UTF-8");
            c.getOutputStream().write(body);
            c.getOutputStream().flush();
            int code = c.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String fmtTemp(String s) {
        try {
            double v = Double.parseDouble(s);
            return String.format(java.util.Locale.US, "%.1f°", v);
        } catch (Exception e) {
            return s + "°";
        }
    }

    private static String fmtHum(String s) {
        try {
            double v = Double.parseDouble(s);
            return Math.round(v) + "%";
        } catch (Exception e) {
            return s + "%";
        }
    }
}
