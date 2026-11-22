package com.glucovista.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.view.View;

/**
 * Ventana flotante compacta de «vidrio» (diseño y colores en VentanaFlotante, puro y probado):
 * [acento | número + flecha | rango / antigüedad]. La tarjeta mide exactamente su contenido.
 * El fondo es translúcido; el texto se dibuja opaco con una sombra suave del color del vidrio
 * para leerse sobre carátulas claras o muy coloridas. Sin animaciones: se redibuja cuando
 * cambia la lectura y cada 20 s para la antigüedad.
 */
public final class GlucoseView extends View {
    private Reading reading;
    private Settings settings = new Settings();
    private boolean alerta;
    private final float dp;
    private final Paint fondo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borde = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint l1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint l2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barra = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Rect bounds = new Rect();
    private final DashPathEffect punteado;

    public GlucoseView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        num.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        if (Build.VERSION.SDK_INT >= 21) {
            num.setFontFeatureSettings("tnum");     // cifras de ancho fijo: el número no "baila"
            num.setLetterSpacing(-0.02f);
        }
        Typeface medio = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        l1.setTypeface(medio);
        l2.setTypeface(medio);
        borde.setStyle(Paint.Style.STROKE);
        punteado = new DashPathEffect(new float[]{6 * dp, 4 * dp}, 0);
    }

    /** alerta: hay una alerta activa sin silenciar (borde sólido y más grueso). */
    public void update(Reading r, Settings s, boolean alerta) {
        reading = r;
        if (s != null) settings = s;
        this.alerta = alerta;
        requestLayout();      // el ancho depende del texto
        invalidate();
    }

    public Settings settings() { return settings; }

    private float e() { return VentanaFlotante.escala(settings.floatSize) * dp; }   // px por "dp de diseño"

    private int estado(long now) { return Ranges.stateOf(reading, settings, now); }

    private String valor() {
        return Apariencia.textoValor(reading == null || !Reading.mgdlValido(reading.mgdl) ? null : reading.mgdl, settings.units);
    }

    private boolean conFlecha(int estado) {
        return estado != Ranges.STALE && reading != null && reading.trend != null;
    }

    private float cifras() {
        num.getTextBounds("0", 0, 1, bounds);
        return bounds.height();
    }

    private void prepararPinceles(float e) {
        num.setTextSize(VentanaFlotante.VALOR * e);
        l1.setTextSize(VentanaFlotante.TEXTO * e);
        l2.setTextSize(VentanaFlotante.TEXTO * e);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        long now = System.currentTimeMillis() / 1000L;
        float e = e();
        prepararPinceles(e);
        int st = estado(now);
        String[] ln = VentanaFlotante.lineas(reading, st, now);
        float col = Math.max(l1.measureText(ln[0]), l2.measureText(ln[1]));
        float w = VentanaFlotante.ancho(num.measureText(valor()) / e, conFlecha(st), cifras() / e, col / e) * e;
        setMeasuredDimension((int) Math.ceil(w), Math.round(VentanaFlotante.ALTO * e));
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.currentTimeMillis() / 1000L;
        float e = e();
        prepararPinceles(e);
        int w = getWidth(), h = getHeight();
        int st = estado(now);
        boolean viejo = st == Ranges.STALE;
        boolean oscuro = Gluco.esOscuro(getContext(), settings);
        VentanaFlotante.Colores k = VentanaFlotante.colores(st, settings, oscuro, alerta);
        float rad = VentanaFlotante.RADIO * e;

        // Vidrio y borde fino del color del rango
        rect.set(0, 0, w, h);
        fondo.setColor(k.fondo);
        c.drawRoundRect(rect, rad, rad, fondo);
        float bw = k.bordeDp * dp;
        borde.setStrokeWidth(bw);
        borde.setColor(k.borde);
        borde.setPathEffect(k.bordePunteado ? punteado : null);
        rect.set(bw / 2, bw / 2, w - bw / 2, h - bw / 2);
        c.drawRoundRect(rect, rad - bw / 2, rad - bw / 2, borde);

        // Barra de acento
        float x = VentanaFlotante.PAD_IZQ * e;
        float bx = VentanaFlotante.BARRA * e;
        barra.setColor(k.acento);
        rect.set(x, h * 0.24f, x + bx, h * 0.76f);
        c.drawRoundRect(rect, bx / 2, bx / 2, barra);
        x += bx + VentanaFlotante.BARRA_NUM * e;

        // Número (opaco, con sombra suave) y flecha del mismo peso
        float sombra = 3f * e;
        String val = valor();
        num.setColor(k.valor);
        num.setShadowLayer(sombra, 0, 0.5f * e, k.sombra);
        float cif = cifras();
        float base = h / 2f + cif / 2f;
        float vw = num.measureText(val);
        // Con poca opacidad la sombra se refuerza (doble pasada) para leerse sobre imágenes claras.
        int pasadas = (!settings.highContrast && VentanaFlotante.opacidad(settings.floatOpacity) < 70) ? 2 : 1;
        for (int i = 0; i < pasadas; i++) c.drawText(val, x, base, num);
        float centro = h / 2f;
        if (viejo && reading != null && Reading.mgdlValido(reading.mgdl)) {
            float t = (settings.highContrast ? 4f : 3f) * e;            // tachado
            barra.setColor(k.texto2);
            rect.set(x - 2 * e, centro - t / 2, x + vw + 2 * e, centro + t / 2);
            c.drawRoundRect(rect, t / 2, t / 2, barra);
        }
        x += vw;
        if (conFlecha(st)) {
            float largo = cif * VentanaFlotante.FLECHA;
            x += VentanaFlotante.NUM_FLECHA * e;
            Draw.trendArrowBold(c, x + largo / 2, centro, largo, reading.trend, k.valor, k.sombra);
            x += largo;
        }
        x += VentanaFlotante.FLECHA_COL * e;

        // Columna: rango arriba, antigüedad abajo, centradas respecto del número
        String[] ln = VentanaFlotante.lineas(reading, st, now);
        float ts = VentanaFlotante.TEXTO * e, salto = ts * VentanaFlotante.INTERLINEA, alto = ts * 0.72f;
        float y1 = centro - salto / 2 + alto / 2;
        l1.setColor(k.texto);
        l1.setShadowLayer(sombra * 0.8f, 0, 0.5f * e, k.sombra);
        l2.setColor(k.texto2);
        l2.setShadowLayer(sombra * 0.8f, 0, 0.5f * e, k.sombra);
        for (int i = 0; i < pasadas; i++) {
            c.drawText(ln[0], x, y1, l1);
            c.drawText(ln[1], x, y1 + salto, l2);
        }
    }
}
