package com.nik.tvlauncher;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Lightweight speed test via Cloudflare's speed endpoint. Returns Mbps + latency/jitter in ms. */
public class SpeedTest {

    public static class Result {
        public double downMbps, upMbps, latMs, jitMs;
        public boolean ok = false;
    }

    private static final String DOWN = "https://speed.cloudflare.com/__down?bytes=";
    private static final String UP = "https://speed.cloudflare.com/__up";
    private static final long CAP_MS = 7000;   // per phase time cap

    public static Result run() {
        Result r = new Result();
        try {
            measureLatency(r);
            r.downMbps = measureDown();
            r.upMbps = measureUp();
            r.ok = true;
        } catch (Exception e) {
            r.ok = false;
        }
        return r;
    }

    private static void measureLatency(Result r) {
        List<Double> rtts = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            try {
                long t0 = System.nanoTime();
                HttpURLConnection c = (HttpURLConnection) new URL(DOWN + "0").openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(4000);
                c.setUseCaches(false);
                InputStream in = c.getInputStream();
                byte[] buf = new byte[64];
                while (in.read(buf) != -1) { /* drain */ }
                in.close();
                c.disconnect();
                double ms = (System.nanoTime() - t0) / 1e6;
                if (i > 0) rtts.add(ms);   // drop warm-up
            } catch (Exception ignore) { }
        }
        if (rtts.isEmpty()) { r.latMs = 0; r.jitMs = 0; return; }
        double min = Double.MAX_VALUE, sum = 0;
        for (double v : rtts) { min = Math.min(min, v); sum += v; }
        double mean = sum / rtts.size();
        double jsum = 0; int jn = 0;
        for (int i = 1; i < rtts.size(); i++) { jsum += Math.abs(rtts.get(i) - rtts.get(i - 1)); jn++; }
        r.latMs = min;
        r.jitMs = jn > 0 ? jsum / jn : 0;
        // keep mean around if min looks odd
        if (r.latMs <= 0) r.latMs = mean;
    }

    private static double measureDown() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(DOWN + "60000000").openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        InputStream in = c.getInputStream();
        byte[] buf = new byte[65536];
        long total = 0;
        long start = System.nanoTime();
        long deadline = start + CAP_MS * 1_000_000L;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (System.nanoTime() > deadline) break;
        }
        double sec = (System.nanoTime() - start) / 1e9;
        in.close();
        c.disconnect();
        if (sec <= 0) return 0;
        return (total * 8.0) / sec / 1e6;
    }

    private static double measureUp() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(UP).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setChunkedStreamingMode(0);
        c.setRequestProperty("Content-Type", "application/octet-stream");
        OutputStream out = c.getOutputStream();
        byte[] chunk = new byte[65536];
        long total = 0;
        long start = System.nanoTime();
        long deadline = start + CAP_MS * 1_000_000L;
        try {
            while (true) {
                out.write(chunk);
                total += chunk.length;
                if (System.nanoTime() > deadline) break;
            }
            out.flush();
            out.close();
        } catch (Exception e) { /* server may cut off */ }
        double sec = (System.nanoTime() - start) / 1e9;
        try { c.getResponseCode(); } catch (Exception ignore) { }
        c.disconnect();
        if (sec <= 0) return 0;
        return (total * 8.0) / sec / 1e6;
    }
}
