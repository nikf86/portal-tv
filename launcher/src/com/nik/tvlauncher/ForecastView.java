package com.nik.tvlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.Locale;

/** Rain (bars) + wind (line) + temperature forecast, drawn to fill its box. */
public class ForecastView extends View {
    private Weather w;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tTemp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tHour = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tRain = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tWind = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public ForecastView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        bar.setColor(Color.parseColor("#7FB2E6")); bar.setAlpha(110);
        line.setColor(Color.parseColor("#6FE3B8")); line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(d * 2.2f); line.setStrokeCap(Paint.Cap.ROUND); line.setStrokeJoin(Paint.Join.ROUND);
        dot.setColor(Color.parseColor("#6FE3B8")); dot.setStyle(Paint.Style.STROKE); dot.setStrokeWidth(d * 2f);
        dotFill.setColor(Color.parseColor("#0A1510"));
        tTemp.setColor(Color.parseColor("#ECEFF3")); tTemp.setTextAlign(Paint.Align.CENTER); tTemp.setFakeBoldText(true);
        tHour.setColor(Color.parseColor("#8A94A6")); tHour.setTextAlign(Paint.Align.CENTER);
        tRain.setColor(Color.parseColor("#9EC3E8")); tRain.setTextAlign(Paint.Align.CENTER);
        tWind.setColor(Color.parseColor("#8FE8CF")); tWind.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(Weather weather) { this.w = weather; invalidate(); }

    @Override
    protected void onDraw(Canvas cv) {
        if (w == null) return;
        int W = getWidth(), H = getHeight();
        if (W == 0 || H == 0) return;
        tTemp.setTextSize(d * 13); tHour.setTextSize(d * 11);
        tRain.setTextSize(d * 10); tWind.setTextSize(d * 10);

        float topPad = d * 30;      // temp row
        float botPad = d * 20;      // hour row
        float plotT = topPad, plotB = H - botPad;
        int n = Weather.NH;
        float slot = (float) W / n;

        double maxWind = 1;
        for (double v : w.hWind) maxWind = Math.max(maxWind, v);
        maxWind *= 1.3;

        // rain bars
        for (int i = 0; i < n; i++) {
            if (w.hLabel[i] == null || w.hLabel[i].isEmpty()) continue;
            float cx = slot * i + slot / 2;
            float h = (float) (w.hProb[i] / 100.0) * (plotB - plotT);
            float bw = slot * 0.44f;
            RectF r = new RectF(cx - bw / 2, plotB - h, cx + bw / 2, plotB);
            cv.drawRoundRect(r, d * 4, d * 4, bar);
            if (w.hProb[i] >= 20)
                cv.drawText(w.hProb[i] + "%", cx, plotB - h - d * 5, tRain);
        }

        // wind line
        Path p = new Path();
        boolean started = false;
        float[] wy = new float[n];
        for (int i = 0; i < n; i++) {
            wy[i] = (float) (plotB - (w.hWind[i] / maxWind) * (plotB - plotT));
            float cx = slot * i + slot / 2;
            if (!started) { p.moveTo(cx, wy[i]); started = true; } else p.lineTo(cx, wy[i]);
        }
        cv.drawPath(p, line);
        for (int i = 0; i < n; i++) {
            float cx = slot * i + slot / 2;
            cv.drawCircle(cx, wy[i], d * 3.2f, dotFill);
            cv.drawCircle(cx, wy[i], d * 3.2f, dot);
            cv.drawText(String.valueOf(Math.round(w.hWind[i])), cx, wy[i] - d * 8, tWind);
        }

        // temp (top) + hour (bottom)
        for (int i = 0; i < n; i++) {
            if (w.hLabel[i] == null || w.hLabel[i].isEmpty()) continue;
            float cx = slot * i + slot / 2;
            cv.drawText(Math.round(w.hTemp[i]) + "°", cx, d * 16, tTemp);
            cv.drawText(w.hLabel[i], cx, H - d * 5, tHour);
        }
    }
}
