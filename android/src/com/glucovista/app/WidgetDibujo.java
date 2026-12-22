package com.glucovista.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;

/**
 * Dibuja los widgets como una imagen (así se ven igual en todos los launchers):
 * tarjeta con los colores de la ventana flotante (rango, paleta, modo y alto contraste),
 * nombre y hora de la lectura, número con flecha y una línea con el rango y el delta.
 * El widget con gráfico agrega las últimas 3 horas con la banda del rango.
 */
final class WidgetDibujo {
    private WidgetDibujo() {}

    static Bitmap dibujar(Reading r, Settings s0, boolean oscuro, int w, int h, float dp, boolean grafico, long now) {
        Settings s = s0.copy();
        s.floatOpacity = 94;                                   // casi opaco sobre el fondo de pantalla
        Bitmap bmp = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        int st = Ranges.stateOf(r, s, now);
        boolean viejo = st == Ranges.STALE;
        VentanaFlotante.Colores k = VentanaFlotante.colores(st, s, oscuro, false);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF rect = new RectF(0, 0, w, h);
        float rad = Math.min(24 * dp, Math.min(w, h) * 0.2f);
        p.setColor(k.fondo);
        c.drawRoundRect(rect, rad, rad, p);
        Paint borde = new Paint(Paint.ANTI_ALIAS_FLAG);
        borde.setStyle(Paint.Style.STROKE);
        float bw = Math.max(1f, k.bordeDp * dp);
        borde.setStrokeWidth(bw);
        borde.setColor(k.borde);
        if (k.bordePunteado) borde.setPathEffect(new DashPathEffect(new float[]{6 * dp, 4 * dp}, 0));
        rect.set(bw / 2, bw / 2, w - bw / 2, h - bw / 2);
        c.drawRoundRect(rect, rad - bw / 2, rad - bw / 2, borde);

        // Zona del número: todo el widget chico, o la izquierda del widget con gráfico
        float zonaW = grafico ? Math.min(w * 0.46f, h * 1.25f) : w;
        float pad = Math.max(8 * dp, Math.min(zonaW, h) * 0.085f);
        Typeface medio = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        float ts = Math.max(9 * dp, Math.min(h * 0.105f, zonaW * 0.11f));

        Paint t1 = new Paint(Paint.ANTI_ALIAS_FLAG);
        t1.setTypeface(medio);
        t1.setTextSize(ts);
        t1.setColor(k.texto2);
        String nombre = WidgetTexto.primerNombre(s.patientName.length() > 0 ? s.patientName : (r == null ? "" : r.patient));
        if (nombre.length() == 0) nombre = "GlucoVista";
        String hora = r != null && r.time != null ? hhmm(r.time) : "";
        // Cabecera como el diseño: «Trini   1 min», «Trini · 18:57» (con gráfico), «URGENTE BAJA» o «Sin datos»
        String[] cab = WidgetTexto.cabecera(r, st, now, nombre, hora, grafico);
        if (WidgetTexto.urgente(st)) { t1.setColor(k.valor); t1.setFakeBoldText(true); }
        float yCab = pad + ts * 0.8f;
        float derW = t1.measureText(cab[1]);
        c.drawText(recortar(cab[0], t1, zonaW - 2 * pad - derW - (derW > 0 ? 6 * dp : 0)), pad, yCab, t1);
        if (derW > 0) c.drawText(cab[1], zonaW - pad - derW, yCab, t1);

        // Número y flecha, lo más grandes que quepan
        String val = Apariencia.textoValor(r == null || !Reading.mgdlValido(r.mgdl) ? null : r.mgdl, s.units);
        boolean flecha = !viejo && r != null && r.trend != null;
        Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
        num.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        if (Build.VERSION.SDK_INT >= 21) num.setFontFeatureSettings("tnum");
        num.setColor(k.valor);
        float disponibleH = h - 2 * pad - ts * 2.6f;
        float size = disponibleH / 0.72f;
        num.setTextSize(size);
        Rect b = new Rect();
        num.getTextBounds("0", 0, 1, b);
        float cif = b.height();
        float anchoMax = zonaW - 2 * pad;
        float total = num.measureText(val) + (flecha ? cif * 0.95f : 0);
        if (total > anchoMax) {
            size *= anchoMax / total;
            num.setTextSize(size);
            num.getTextBounds("0", 0, 1, b);
            cif = b.height();
        }
        float centroY = pad + ts * 1.3f + disponibleH / 2f + ts * 0.15f;
        float vw = num.measureText(val);
        c.drawText(val, pad, centroY + cif / 2f, num);
        if (viejo && r != null && Reading.mgdlValido(r.mgdl)) {
            Paint tach = new Paint(Paint.ANTI_ALIAS_FLAG);
            tach.setColor(k.texto2);
            float g = Math.max(2 * dp, cif * 0.07f);
            rect.set(pad - 2 * dp, centroY - g / 2, pad + vw + 2 * dp, centroY + g / 2);
            c.drawRoundRect(rect, g / 2, g / 2, tach);
        }
        if (flecha) {
            float largo = cif * 0.8f;
            Draw.trendArrowBold(c, pad + vw + cif * 0.12f + largo / 2, centroY, largo, r.trend, k.valor, k.vidrio);
        }

        // Pie: rango y delta (o «Sin datos · hace 24 min»)
        Paint t2 = new Paint(Paint.ANTI_ALIAS_FLAG);
        t2.setTypeface(medio);
        t2.setTextSize(ts);
        t2.setColor(k.texto);
        c.drawText(recortar(WidgetTexto.pie(r, st, now, s.units, grafico), t2, zonaW - 2 * pad), pad, h - pad, t2);

        if (grafico) dibujarGrafico(c, r, s, k, zonaW, pad, w, h, dp, ts, now, viejo);
        return bmp;
    }

    private static void dibujarGrafico(Canvas c, Reading r, Settings s, VentanaFlotante.Colores k, float x0, float pad,
                                       int w, int h, float dp, float ts, long now, boolean viejo) {
        float L = x0 + pad * 0.4f, R = w - pad, T = pad, B = h - pad - ts * 1.3f;
        if (R - L < 40 * dp) return;
        long t1 = now, t0 = now - 3 * 3600;
        float vMin = 40, vMax = 300;
        if (r != null) for (long[] q : r.history) if (q[0] >= t0 && q[1] + 20 > vMax) vMax = Math.min(450, q[1] + 20);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Banda del rango
        float yA = y(s.high, vMin, vMax, T, B), yB = y(s.low, vMin, vMax, T, B);
        p.setColor((0x26 << 24) | (k.acento & 0xFFFFFF));
        c.drawRoundRect(new RectF(L, yA, R, yB), 6 * dp, 6 * dp, p);
        // Etiquetas de tiempo
        Paint et = new Paint(Paint.ANTI_ALIAS_FLAG);
        et.setTextSize(ts * 0.85f);
        et.setColor(k.texto2);
        c.drawText("\u22123 h", L, h - pad, et);
        String ah = "ahora";
        c.drawText(ah, R - et.measureText(ah), h - pad, et);
        if (r == null || r.history.isEmpty()) return;
        // Línea (cortada en huecos de más de 25 min)
        Paint lin = new Paint(Paint.ANTI_ALIAS_FLAG);
        lin.setStyle(Paint.Style.STROKE);
        lin.setStrokeWidth(Math.max(2 * dp, h * 0.018f));
        lin.setStrokeJoin(Paint.Join.ROUND);
        lin.setStrokeCap(Paint.Cap.ROUND);
        lin.setColor(viejo ? k.texto2 : k.valor);
        Path path = new Path();
        long prev = -1;
        float ux = 0, uy = 0;
        boolean hay = false;
        for (long[] q : r.history) {
            if (q[0] < t0 || q[0] > t1 + 600) continue;
            float x = L + (q[0] - t0) / (float) (t1 - t0) * (R - L), yy = y(q[1], vMin, vMax, T, B);
            if (prev < 0 || q[0] - prev > 25 * 60) path.moveTo(x, yy); else path.lineTo(x, yy);
            prev = q[0]; ux = x; uy = yy; hay = true;
        }
        if (!hay) return;
        c.drawPath(path, lin);
        float rp = lin.getStrokeWidth() * 1.6f;
        p.setColor(0xFFFFFFFF);
        c.drawCircle(ux, uy, rp + Math.max(1.5f * dp, rp * 0.33f), p);
        p.setColor(viejo ? k.texto2 : k.valor);
        c.drawCircle(ux, uy, rp, p);
    }

    private static float y(float v, float vMin, float vMax, float T, float B) {
        float c = Math.max(vMin, Math.min(vMax, v));
        return T + (1 - (c - vMin) / (vMax - vMin)) * (B - T);
    }

    private static String hhmm(long t) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(t * 1000L);
        int hh = cal.get(java.util.Calendar.HOUR_OF_DAY), mm = cal.get(java.util.Calendar.MINUTE);
        return (hh < 10 ? "0" : "") + hh + ":" + (mm < 10 ? "0" : "") + mm;
    }

    private static String recortar(String s, Paint p, float max) {
        if (max <= 0) return "";
        if (p.measureText(s) <= max) return s;
        String e = "\u2026";
        int n = s.length();
        while (n > 0 && p.measureText(s.substring(0, n) + e) > max) n--;
        return n > 0 ? s.substring(0, n) + e : "";
    }
}
