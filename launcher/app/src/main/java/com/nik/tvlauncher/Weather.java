package com.nik.tvlauncher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/** Live weather for Chania Airport (Chorafakia) from Open-Meteo. No API key. */
public class Weather {
    public static final int NH = 8;   // hourly points for the graph

    public double tempNow, hi, lo, windKmh, gustKmh, rainMm;
    public int code, precipProb, windDeg;

    public final String[] hLabel = new String[NH];
    public final double[] hTemp = new double[NH];
    public final int[] hCode = new int[NH];
    public final int[] hProb = new int[NH];
    public final double[] hMM = new double[NH];
    public final double[] hWind = new double[NH];

    private static final String URL_STR =
        "https://api.open-meteo.com/v1/forecast" +
        "?latitude=35.5317&longitude=24.1497" +
        "&current=temperature_2m,weather_code,wind_speed_10m,wind_gusts_10m,wind_direction_10m,precipitation" +
        "&hourly=temperature_2m,weather_code,precipitation_probability,precipitation,wind_speed_10m" +
        "&daily=temperature_2m_max,temperature_2m_min" +
        "&timezone=Europe%2FAthens&forecast_days=2";

    private static final String[] COMPASS =
        {"Β","ΒΒΑ","ΒΑ","ΑΒΑ","Α","ΑΝΑ","ΝΑ","ΝΝΑ","Ν","ΝΝΔ","ΝΔ","ΔΝΔ","Δ","ΔΒΔ","ΒΔ","ΒΒΔ"};

    public String windDir() { return COMPASS[(int) Math.round(windDeg / 22.5) % 16]; }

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
        JSONArray hprec = hourly.optJSONArray("precipitation");
        JSONArray hwind = hourly.optJSONArray("wind_speed_10m");

        String curKey = curTime.length() >= 13 ? curTime.substring(0, 13) : curTime;
        int idx = 0;
        for (int i = 0; i < ht.length(); i++) {
            if (ht.getString(i).substring(0, 13).compareTo(curKey) >= 0) { idx = i; break; }
        }
        if (hprob != null && idx < hprob.length()) w.precipProb = hprob.getInt(idx);

        for (int j = 0; j < NH; j++) {
            int k = idx + j;
            if (k < ht.length()) {
                w.hTemp[j] = htemp.getDouble(k);
                w.hCode[j] = hcode.getInt(k);
                w.hProb[j] = (hprob != null && k < hprob.length()) ? hprob.getInt(k) : 0;
                w.hMM[j] = (hprec != null && k < hprec.length()) ? hprec.getDouble(k) : 0;
                w.hWind[j] = (hwind != null && k < hwind.length()) ? hwind.getDouble(k) : 0;
                w.hLabel[j] = (j == 0) ? "Τώρα" : ht.getString(k).substring(11, 16);
            } else {
                w.hLabel[j] = "";
            }
        }

        JSONObject daily = root.getJSONObject("daily");
        w.hi = daily.getJSONArray("temperature_2m_max").getDouble(0);
        w.lo = daily.getJSONArray("temperature_2m_min").getDouble(0);
        return w;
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

    public static int iconFor(int code) {
        if (code == 0 || code == 1) return R.drawable.ic_w_clear;
        if (code == 2) return R.drawable.ic_w_partly;
        if (code == 3) return R.drawable.ic_w_cloud;
        if (code == 45 || code == 48) return R.drawable.ic_w_fog;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return R.drawable.ic_w_snow;
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82) || (code >= 95)) return R.drawable.ic_w_rain;
        return R.drawable.ic_w_cloud;
    }
}
