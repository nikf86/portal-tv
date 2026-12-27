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

    public static volatile String lastStatus = "";   // shown on the dashboard for diagnosis
    private static volatile String lastReadStatus = "";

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
        int okN = 0; String firstErr = null;
        for (String[] r : rooms) {
            Room room = new Room();
            room.name = r[0];
            String t = readState(b, tk, r[1]);
            if (t == null && firstErr == null) firstErr = lastReadStatus;
            String h = r.length > 2 ? readState(b, tk, r[2]) : null;
            if (t != null) {
                room.temp = fmtTemp(t);
                room.ok = true;
                okN++;
            }
            if (h != null) {
                room.hum = fmtHum(h);
            }
            out.add(room);
        }
        if (okN > 0) lastStatus = "OK " + okN + "/" + rooms.size();
        else if (firstErr != null) lastStatus = firstErr;
        else lastStatus = "χωρίς δεδομένα";
        return out;
    }

    /** Raw-socket GET so the Authorization header is transmitted exactly as-is. */
    private static String readState(String base, String token, String entity) {
        if (entity == null || entity.isEmpty()) return null;
        java.net.Socket s = null;
        try {
            java.net.URI uri = java.net.URI.create(base + "/api/states/" + entity);
            int port = uri.getPort() == -1 ? 80 : uri.getPort();
            s = new java.net.Socket();
            s.connect(new java.net.InetSocketAddress(uri.getHost(), port), 4000);
            s.setSoTimeout(6000);
            String req = "GET " + uri.getRawPath() + " HTTP/1.1\r\n"
                    + "Host: " + uri.getHost() + ":" + port + "\r\n"
                    + "Authorization: Bearer " + token.trim() + "\r\n"
                    + "Accept: application/json\r\n"
                    + "Connection: close\r\n\r\n";
            java.io.OutputStream os = s.getOutputStream();
            os.write(req.getBytes("UTF-8")); os.flush();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            java.io.InputStream is = s.getInputStream();
            while ((n = is.read(buf)) != -1) bo.write(buf, 0, n);
            String resp = bo.toString("UTF-8");
            int sp = resp.indexOf("\r\n\r\n");
            String head = sp >= 0 ? resp.substring(0, sp) : resp;
            String body = sp >= 0 ? resp.substring(sp + 4) : "";
            int code = 0;
            try { code = Integer.parseInt(head.split("\r\n")[0].split(" ")[1]); } catch (Exception e) {}
            if (code != 200) { lastReadStatus = (code == 401 ? "401 μη έγκυρο token" : "HTTP " + code); android.util.Log.e("TVL", "raw " + code + " " + entity); return null; }
            lastReadStatus = "OK";
            if (head.toLowerCase().contains("transfer-encoding: chunked")) body = dechunk(body);
            JSONObject o = new JSONObject(body.trim());
            String st = o.optString("state", "");
            if (st.isEmpty() || st.equals("unknown") || st.equals("unavailable")) return null;
            return st;
        } catch (java.net.SocketTimeoutException e) {
            lastReadStatus = "λήξη χρόνου (δίκτυο)"; return null;
        } catch (java.net.ConnectException e) {
            lastReadStatus = "αδύνατη σύνδεση (URL/δίκτυο)"; return null;
        } catch (java.net.UnknownHostException e) {
            lastReadStatus = "λάθος διεύθυνση (URL)"; return null;
        } catch (Exception e) {
            lastReadStatus = "σφάλμα: " + e.getClass().getSimpleName();
            android.util.Log.e("TVL", "raw err " + entity + " " + e);
            return null;
        } finally {
            if (s != null) try { s.close(); } catch (Exception e) {}
        }
    }

    private static String dechunk(String b) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        try {
            while (i < b.length()) {
                int nl = b.indexOf("\r\n", i);
                if (nl < 0) break;
                int len = Integer.parseInt(b.substring(i, nl).trim(), 16);
                if (len == 0) break;
                int start = nl + 2;
                if (start + len > b.length()) break;
                sb.append(b, start, start + len);
                i = start + len + 2;
            }
        } catch (Exception e) { return b; }
        return sb.toString();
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
