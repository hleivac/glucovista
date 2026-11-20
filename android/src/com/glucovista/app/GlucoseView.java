package com.glucovista.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * Recuadro pequeño de la ventana flotante: valor, flecha, antigüedad, colores de rango
 * y estado "sin datos recientes" (gris, número tachado).
 */
public final class GlucoseView extends View {
    private Reading reading;
    private Settings settings = new Settings();
    private final float dp;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public GlucoseView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        big.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        small.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(3 * dp);
    }

    public void update(Reading r, Settings s) {
        reading = r;
        if (s != null) settings = s;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.currentTimeMillis() / 1000L;
        int w = getWidth(), h = getHeight();
        int state = Ranges.stateOf(reading, settings, now);
        boolean fresh = state != Ranges.STALE;
        int color = Ranges.COLORS[state];

        rect.set(1.5f * dp, 1.5f * dp, w - 1.5f * dp, h - 1.5f * dp);
        float rad = 16 * dp;
        bg.setColor(fresh ? 0xF0070A12 : 0xF02B303B);
        c.drawRoundRect(rect, rad, rad, bg);
        border.setColor(color);
        if (!fresh) border.setPathEffect(new android.graphics.DashPathEffect(new float[]{8 * dp, 6 * dp}, 0));
        else border.setPathEffect(null);
        c.drawRoundRect(rect, rad, rad, border);

        String val = reading != null && reading.mgdl != null ? String.valueOf(reading.mgdl) : "---";
        float pad = 12 * dp;
        float valSize = h * 0.52f;
        big.setTextSize(valSize);
        big.setColor(fresh ? color : 0xFFB8BFCC);
        float vw = big.measureText(val);
        float baseY = h * 0.60f;
        c.drawText(val, pad, baseY, big);
        if (!fresh) {
            Paint strike = new Paint(Paint.ANTI_ALIAS_FLAG);
            strike.setColor(0xFFE6E9EF);
            strike.setStrokeWidth(4 * dp);
            float my = baseY - valSize * 0.36f;
            c.drawLine(pad - 2 * dp, my, pad + vw + 2 * dp, my, strike);
        }
        if (fresh && reading.trend != null) {
            float as = h * 0.40f;
            Draw.trendArrow(c, pad + vw + 8 * dp + as / 2, baseY - valSize * 0.36f, as, reading.trend, color);
        }

        Integer age = reading == null ? null : reading.ageMinutes(now);
        String line;
        if (reading == null || reading.mgdl == null) line = "Sin datos";
        else if (fresh) line = Ranges.SHORT[state] + " · " + Ranges.ageText(age);
        else line = "SIN DATOS · " + (age == null ? "hora desconocida" : Ranges.ageText(age));
        small.setTextSize(h * 0.17f);
        small.setColor(fresh ? 0xFFE7ECF5 : 0xFFFFFFFF);
        float maxW = w - 2 * pad;
        while (small.measureText(line) > maxW && small.getTextSize() > 8 * dp) small.setTextSize(small.getTextSize() - dp);
        c.drawText(line, pad, h - pad * 0.95f, small);
    }
}
