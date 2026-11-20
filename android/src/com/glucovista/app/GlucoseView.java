package com.glucovista.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * Ventana flotante en estilo Material 3: tarjeta de esquinas de 28 dp con el fondo tonal
 * del rango (tono 30 del color del rango), valor y flecha en tono 90 y antigüedad en tono 80.
 * Sin datos recientes: esquema neutro gris, valor atenuado con una barra de tachado redondeada.
 */
public final class GlucoseView extends View {
    private Reading reading;
    private Settings settings = new Settings();
    private final float dp;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();


    public GlucoseView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        big.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        small.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
        boolean oscuro = Gluco.esOscuro(getContext(), settings);
        int[] sc = GlucoseViewScheme.of(state, settings, oscuro);

        rect.set(0, 0, w, h);
        float rad = 28 * dp;
        bg.setColor(sc[0]);
        c.drawRoundRect(rect, rad, rad, bg);
        if (sc[3] != 0) {   // alto contraste: borde grueso del color del rango
            Paint borde = new Paint(Paint.ANTI_ALIAS_FLAG);
            borde.setStyle(Paint.Style.STROKE);
            borde.setStrokeWidth(4 * dp);
            borde.setColor(sc[3]);
            if (!fresh) borde.setPathEffect(new android.graphics.DashPathEffect(new float[]{10 * dp, 6 * dp}, 0));
            RectF r2 = new RectF(2 * dp, 2 * dp, w - 2 * dp, h - 2 * dp);
            c.drawRoundRect(r2, rad - 2 * dp, rad - 2 * dp, borde);
        }

        String val = Apariencia.textoValor(reading == null ? null : reading.mgdl, settings.units);
        float padX = 20 * dp;
        float valSize = h * 0.50f;
        big.setTextSize(valSize);
        big.setColor(sc[1]);
        float vw = big.measureText(val);
        float baseY = h * 0.58f;
        c.drawText(val, padX, baseY, big);
        float mid = baseY - valSize * 0.36f;
        if (!fresh) {
            // Tachado M3: barra redondeada sobre el número atenuado.
            bar.setColor(sc[2]);
            float t = (settings.highContrast ? 8 : 5) * dp;
            c.drawRoundRect(new RectF(padX - 4 * dp, mid - t / 2, padX + vw + 4 * dp, mid + t / 2), t / 2, t / 2, bar);
        } else if (reading.trend != null) {
            float as = h * 0.36f;
            Draw.trendArrow(c, padX + vw + 10 * dp + as / 2, mid, as, reading.trend, sc[1]);  // 10 dp de aire con el número
        }

        Integer age = reading == null ? null : reading.ageMinutes(now);
        String line;
        if (reading == null || reading.mgdl == null) line = "Sin datos";
        else if (fresh) line = Ranges.SHORT[state] + " · " + Ranges.ageText(age);
        else line = "Sin datos · " + (age == null ? "hora desconocida" : Ranges.ageText(age));
        small.setTextSize(h * 0.17f);
        small.setColor(sc[2]);
        float maxW = w - 2 * padX;
        while (small.measureText(line) > maxW && small.getTextSize() > 8 * dp) small.setTextSize(small.getTextSize() - dp);
        c.drawText(line, padX, h - 16 * dp, small);
    }
}
