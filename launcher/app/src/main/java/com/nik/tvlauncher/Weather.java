package com.nik.tvlauncher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/** Live weather for Chania Airport (Chorafakia) from Open-Meteo. No API key. */
public class Weather {
    public double tempNow, hi, lo, windKmh, gustKmh, rainMm, tmrHi, tmrLo;
    public int code, precipProb, tmrCode;
    public int windDeg;
    public final double[] hTemp = new double[3];
    public final int[] hCode = new int[3];
    public final int[] hProb = new int[3];
    public final String[] hLabel = new String[3];
    public String tmrLabel = "Tmr";

    private static final String URL_STR =
        "https://api.open-meteo.com/v1/forecast" +
        "?latitude=35.5317&longitude=24.1497" +
        "&current=temperature_2m,weather_code,wind_speed_10m,wind_gusts_10m,wind_direction_10m,precipitation" +
        "&hourly=temperature_2m,weather_code,precipitation_probability" +
        "&daily=temperature_2m_max,temperature_2m_min,weather_code" +
        "&timezone=Europe%2FAthens&forecast_days=2";

    private static final String[] DOW =
        {"Κυρ","Δευ","Τρι","Τετ","Πεμ","Παρ","Σαβ"};
    private static final String[] COMPASS =
        {"Β","ΒΒΑ","ΒΑ","ΑΒΑ","Α","ΑΝΑ","ΝΑ","ΝΝΑ","Ν","ΝΝΔ","ΝΔ","ΔΝΔ","Δ","ΔΒΔ","ΒΔ","ΒΒΔ"};

    public String windDir() { return COMPASS[(int)Math.round(windDeg / 22.5) % 16]; }

    public static Weather fetch() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(URL_STR).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(7000);
        c.setRequestProperty("User-Agent", "tvlauncher");
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        } finally {
            c.disconnect();
        }
        JSONObject root = new JSONObject(sb.toString());
        Weather w = new Weather();

        JSONObject cur = root.getJSONObject("current");
        w.tempNow = cur.getDouble("temperature_2m");
        w.code = cur.getInt("weather_code");
        w.windKmh = cur.getDouble("wind_speed_10m");
        w.gustKmh = cur.getDouble("wind_gusts_10m");
        w.windDeg = cur.getInt("wind_direction_10m");
        w.rainMm = cur.getDouble("precipitation");
        String curTime = cur.getString("time");

        JSONObject hourly = root.getJSONObject("hourly");
        JSONArray ht = hourly.getJSONArray("time");
        JSONArray htemp = hourly.getJSONArray("temperature_2m");
        JSONArray hcode = hourly.getJSONArray("weather_code");
        JSONArray hprob = hourly.optJSONArray("precipitation_probability");

        String curKey = curTime.length() >= 13 ? curTime.substring(0, 13) : curTime;
        int idx = 0;
        for (int i = 0; i < ht.length(); i++) {
            if (ht.getString(i).substring(0, 13).compareTo(curKey) >= 0) { idx = i; break; }
        }
        if (hprob != null && idx < hprob.length()) w.precipProb = hprob.getInt(idx);

        for (int j = 0; j < 3; j++) {
            int k = idx + 1 + j;
            if (k < ht.length()) {
                w.hTemp[j] = htemp.getDouble(k);
                w.hCode[j] = hcode.getInt(k);
                w.hProb[j] = (hprob != null && k < hprob.length()) ? hprob.getInt(k) : 0;
                String t = ht.getString(k);
                w.hLabel[j] = t.substring(11, 16);
            } else {
                w.hLabel[j] = "";
            }
        }

        JSONObject daily = root.getJSONObject("daily");
        JSONArray dmax = daily.getJSONArray("temperature_2m_max");
        JSONArray dmin = daily.getJSONArray("temperature_2m_min");
        JSONArray dcode = daily.getJSONArray("weather_code");
        JSONArray dtime = daily.getJSONArray("time");
        w.hi = dmax.getDouble(0);
        w.lo = dmin.getDouble(0);
        if (dmax.length() > 1) {
            w.tmrHi = dmax.getDouble(1);
            w.tmrLo = dmin.getDouble(1);
            w.tmrCode = dcode.getInt(1);
            w.tmrLabel = dowLabel(dtime.getString(1));
        }
        return w;
    }

    private static String dowLabel(String isoDate) {
        try {
            int y = Integer.parseInt(isoDate.substring(0, 4));
            int m = Integer.parseInt(isoDate.substring(5, 7));
            int d = Integer.parseInt(isoDate.substring(8, 10));
            // Zeller-ish via simple algorithm
            int[] t = {0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4};
            int yy = y - (m < 3 ? 1 : 0);
            int dow = (yy + yy / 4 - yy / 100 + yy / 400 + t[m - 1] + d) % 7; // 0=Sun
            return DOW[dow];
        } catch (Exception e) {
            return "Tmr";
        }
    }

    /** WMO weather code -> short Greek label. */
    public static String label(int code) {
        if (code == 0) return "Αίθριος";
        if (code == 1) return "Σχεδόν αίθριος";
        if (code == 2) return "Αραιή συννεφιά";
        if (code == 3) return "Συννεφιά";
        if (code == 45 || code == 48) return "Ομίχλη";
        if (code >= 51 && code <= 57) return "Ψιχάλα";
        if (code >= 61 && code <= 65) return "Βροχή";
        if (code == 66 || code == 67) return "Παγωμένη βροχή";
        if (code >= 71 && code <= 77) return "Χιόνι";
        if (code >= 80 && code <= 82) return "Μπόρες";
        if (code == 85 || code == 86) return "Χιονοπτώσεις";
        if (code == 95) return "Καταιγίδα";
        if (code == 96 || code == 99) return "Καταιγίδα με χαλάζι";
        return "—";
    }
}
