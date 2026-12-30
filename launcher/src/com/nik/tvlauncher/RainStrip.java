package com.nik.tvlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import java.util.Locale;

/**
 * Minimal 8-hour rainfall-intensity outlook: one slim bar per hour, height = mm of rain,
 * scaled to the peak hour so light drizzle is still visible. Shows a quiet "no rain" line
 * when the next 8h are dry. Deliberately tiny and dependency-free.
 */
public class RainStrip extends View {

    private final double[] mm = new double[Weather.NH];
    private final String[] hr = new String[Weather.NH];
    private boolean hasData = false;
    private boolean anyRain = false;
    private double maxMM = 0;

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lab = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint val = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public RainStrip(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        base.setColor(Color.parseColor("#2A3443"));
        base.setStrokeWidth(Math.max(1f, d));
        lab.setColor(Color.parseColor("#6E7A88"));
        lab.setTextSize(9 * d);
        lab.setTextAlign(Paint.Align.CENTER);
        val.setColor(Color.parseColor("#9FC9E6"));
        val.setTextSize(9 * d);
        val.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(Weather w) {
        anyRain = false;
        maxMM = 0;
        for (int i = 0; i < Weather.NH; i++) {
            double v = (w != null) ? w.hMM[i] : 0;
            if (v < 0) v = 0;
            mm[i] = v;
            if (v >= 0.1) anyRain = true;
            if (v > maxMM) maxMM = v;
            String l = (w != null) ? w.hLabel[i] : "";
            if (l == null || l.isEmpty()) hr[i] = "";
            else if (l.startsWith("Τ")) hr[i] = "τώρα";              // "Τώρα"
            else hr[i] = (l.length() >= 2) ? l.substring(0, 2) : l;  // "HH" from "HH:MM"
        }
        hasData = (w != null);
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int wd = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(wd, Math.round(66 * d));
    }

    private static String fmtMM(double v) {
        if (v >= 10) return String.valueOf(Math.round(v));
        return String.format(Locale.US, "%.1f", v);
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        float labelH = 14 * d, topPad = 11 * d;
        float baseY = h - labelH;
        float topY = topPad;

        if (!hasData || !anyRain) {
            Paint msg = new Paint(Paint.ANTI_ALIAS_FLAG);
            msg.setColor(Color.parseColor("#6E7A88"));
            msg.setTextSize(11 * d);
            String t = hasData ? "Χωρίς βροχή τις επόμενες 8 ώρες" : "Βροχή 8ω — φόρτωση…";
            cv.drawText(t, 0, h / 2f + 4 * d, msg);
            return;
        }

        int n = Weather.NH;
        float slot = (float) w / n;
        float bw = Math.min(slot * 0.42f, 10 * d);
        float span = baseY - topY;
        double scale = Math.max(maxMM, 2.0);   // floor so light rain still reads

        cv.drawLine(0, baseY, w, baseY, base);  // baseline

        for (int i = 0; i < n; i++) {
            float cx = slot * (i + 0.5f);
            double v = mm[i];
            float frac = (float) Math.min(1.0, v / scale);
            float bh = span * frac;
            float top = baseY - Math.max(bh, v >= 0.1 ? 2 * d : 0);
            int alpha = 70 + Math.round(frac * 150);   // 70..220
            bar.setColor(Color.argb(alpha, 0x6F, 0xC0, 0xE6));
            RectF r = new RectF(cx - bw / 2f, top, cx + bw / 2f, baseY);
            float rad = Math.min(bw / 2f, 4 * d);
            cv.drawRoundRect(r, rad, rad, bar);
            if (v >= 0.3) cv.drawText(fmtMM(v), cx, top - 3 * d, val);   // mm on notable hours
            if (i % 2 == 0 && hr[i] != null && !hr[i].isEmpty())
                cv.drawText(hr[i], cx, h - 3 * d, lab);
        }
    }
}
