package com.nik.tvlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

public class RainStrip extends View {

    private static final int ROWS = 4;
    private static final double[] LEVELS = {0.1, 0.5, 2.0, 5.0};
    private static final double HEAVY = 5.0;

    private final double[] mm = new double[Weather.NH];
    private final String[] hr = new String[Weather.NH];
    private boolean hasData = false;
    private boolean anyRain = false;

    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lab = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public RainStrip(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        dot.setColor(Color.parseColor("#6FC0E6"));
        hot.setColor(Color.parseColor("#E2574B"));
        dim.setColor(Color.parseColor("#202A37"));
        lab.setColor(Color.parseColor("#6E7A88"));
        lab.setTextSize(9 * d);
        lab.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(Weather w) {
        anyRain = false;
        for (int i = 0; i < Weather.NH; i++) {
            double v = (w != null) ? w.hMM[i] : 0;
            if (v < 0) v = 0;
            mm[i] = v;
            if (v >= LEVELS[0]) anyRain = true;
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

    private static int litFor(double v) {
        int lit = 0;
        for (double t : LEVELS) if (v >= t) lit++;
        return lit;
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
            String t = hasData ? "Δεν αναμένεται βροχή τις επόμενες 8 ώρες." : "Βροχή 8ω — φόρτωση…";
            cv.drawText(t, 0, h / 2f + 4 * d, msg);
            return;
        }

        int n = Weather.NH;
        float slot = (float) w / n;
        float span = baseY - topY;
        float rowH = span / ROWS;
        float rDot = Math.min(rowH * 0.34f, 3.2f * d);

        for (int i = 0; i < n; i++) {
            float cx = slot * (i + 0.5f);
            double v = mm[i];
            int lit = litFor(v);
            boolean heavy = v > HEAVY;
            for (int r = 0; r < ROWS; r++) {
                float cy = baseY - (r + 0.5f) * rowH;
                Paint p;
                if (r >= lit) p = dim;
                else if (heavy && r == lit - 1) p = hot;
                else p = dot;
                cv.drawCircle(cx, cy, rDot, p);
            }
            if (i % 2 == 0 && hr[i] != null && !hr[i].isEmpty())
                cv.drawText(hr[i], cx, h - 3 * d, lab);
        }
    }
}
