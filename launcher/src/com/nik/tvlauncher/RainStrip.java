package com.nik.tvlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/**
 * Minimal 8-hour rainfall-intensity outlook as a dotted bar graph: each hour is a column of
 * dots filled from the bottom, height = mm of rain scaled to the peak hour (so light drizzle
 * still reads). Unlit dots stay as a faint grid. Shows a quiet "no rain" line when dry.
 */
public class RainStrip extends View {

    private static final int ROWS = 6;   // dot positions per hour column

    private final double[] mm = new double[Weather.NH];
    private final String[] hr = new String[Weather.NH];
    private boolean hasData = false;
    private boolean anyRain = false;
    private double maxMM = 0;

    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lab = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public RainStrip(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        dim.setColor(Color.parseColor("#202A37"));   // faint grid
        lab.setColor(Color.parseColor("#6E7A88"));
        lab.setTextSize(9 * d);
        lab.setTextAlign(Paint.Align.CENTER);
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
            else if (l.startsWith("Τ")) hr[i] = "τώρα";
            else hr[i] = (l.length() >= 2) ? l.substring(0, 2) : l;
        }
        hasData = (w != null);
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int wd = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(wd, Math.round(66 * d));
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        float labelH = 14 * d, topPad = 6 * d;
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
        float span = baseY - topY;
        float rowH = span / ROWS;
        float rDot = Math.min(rowH * 0.34f, 3f * d);
        double scale = Math.max(maxMM, 2.0);   // floor so light rain still reads

        for (int i = 0; i < n; i++) {
            float cx = slot * (i + 0.5f);
            double v = mm[i];
            float frac = (float) Math.min(1.0, v / scale);
            int lit = (int) Math.ceil(frac * ROWS);
            if (v >= 0.1 && lit < 1) lit = 1;
            int alpha = 110 + Math.round(frac * 145);   // brighter with intensity
            dot.setColor(Color.argb(alpha, 0x6F, 0xC0, 0xE6));
            for (int r = 0; r < ROWS; r++) {
                float cy = baseY - (r + 0.5f) * rowH;
                cv.drawCircle(cx, cy, rDot, r < lit ? dot : dim);
            }
            if (i % 2 == 0 && hr[i] != null && !hr[i].isEmpty())
                cv.drawText(hr[i], cx, h - 3 * d, lab);
        }
    }
}
