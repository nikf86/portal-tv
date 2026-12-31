package com.nik.tvlauncher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Full-screen view of the Chania rooms camera feed (camera.chania_rooms),
 * drawn server-side by the Card Camera integration. We fetch the current
 * frame from Home Assistant's camera_proxy using the long-lived token the
 * launcher already stores, so there is no HA chrome and no login. Each fetch
 * makes HA draw a fresh frame. Auto-refreshes while open.
 */
public class GraphsActivity extends Activity {

    public static final String EXTRA_CAMERA = "camera_entity";
    private static final long REFRESH_MS = 20000L;

    private String camera = "camera.chania_rooms";
    private ImageView image;
    private TextView status;
    private final Handler h = new Handler(Looper.getMainLooper());
    private volatile boolean running = true;
    private String base, token;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0B0D10")); // fallback until bg set below

        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#9AA6B2"));
        status.setTextSize(18);
        status.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.gravity = Gravity.CENTER;
        root.addView(status, slp);

        setContentView(root);

        String ce = getIntent() != null ? getIntent().getStringExtra(EXTRA_CAMERA) : null;
        if (ce != null && !ce.trim().isEmpty()) camera = ce.trim();

        // Section background: twilight for Flight Radar, cool-blue for the Graphs.
        root.setBackgroundResource(camera.equals("camera.chania_flight")
                ? R.drawable.bg_flight : R.drawable.bg_graphs);

        base = Prefs.base(this).trim();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        token = Prefs.token(this).trim();

        if (base.isEmpty() || token.isEmpty()) {
            status.setText("\u03a3\u03c5\u03bd\u03b4\u03ad\u03c3\u03c4\u03b5 \u03c0\u03c1\u03ce\u03c4\u03b1 \u03c4\u03bf Home Assistant");
            return;
        }
        status.setText("\u03a6\u03cc\u03c1\u03c4\u03c9\u03c3\u03b7\u2026");
        startLoop();
    }

    private void startLoop() {
        new Thread(this::fetchOnce, "chania-cam").start();
    }

    private void fetchOnce() {
        Bitmap bmp = null;
        String err = null;
        HttpURLConnection c = null;
        try {
            URL u = new URL(base + "/api/camera_proxy/" + camera);
            c = (HttpURLConnection) u.openConnection();
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            int code = c.getResponseCode();
            if (code == 200) {
                InputStream in = c.getInputStream();
                bmp = BitmapFactory.decodeStream(in);
                try { in.close(); } catch (Throwable ignored) { }
                if (bmp == null) err = "\u0391\u03b4\u03cd\u03bd\u03b1\u03c4\u03b7 \u03b1\u03c0\u03bf\u03ba\u03c9\u03b4\u03b9\u03ba\u03bf\u03c0\u03bf\u03af\u03b7\u03c3\u03b7 \u03b5\u03b9\u03ba\u03cc\u03bd\u03b1\u03c2";
            } else {
                err = "HA " + code;
            }
        } catch (Throwable t) {
            err = "\u0391\u03b4\u03cd\u03bd\u03b1\u03c4\u03b7 \u03c3\u03cd\u03bd\u03b4\u03b5\u03c3\u03b7 \u03c3\u03c4\u03bf HA";
        } finally {
            if (c != null) c.disconnect();
        }
        final Bitmap fb = bmp;
        final String fe = err;
        h.post(() -> {
            if (!running) return;
            if (fb != null) {
                image.setImageBitmap(fb);
                status.setText("");
            } else if (image.getDrawable() == null) {
                status.setText(fe == null ? "\u2014" : fe);
            }
            h.postDelayed(() -> { if (running) startLoop(); }, REFRESH_MS);
        });
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_BACK) { finish(); return true; }
        return super.onKeyDown(keyCode, e);
    }

    @Override
    protected void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
