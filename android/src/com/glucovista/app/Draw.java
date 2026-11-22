package com.glucovista.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

/** Dibujo compartido: flechas de tendencia e ícono numérico de la barra de estado. */
public final class Draw {
    private Draw() {}

    /** Flecha centrada en (cx,cy). trend -3..3; dobles para ±3. */
    public static void trendArrow(Canvas c, float cx, float cy, float size, Integer trend, int color) {
        if (trend == null) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        int t = trend;
        if (t == 3 || t == -3) {
            float deg = t > 0 ? 90 : -90;
            one(c, cx - size * 0.22f, cy, size * 0.9f, deg, p);
            one(c, cx + size * 0.22f, cy, size * 0.9f, deg, p);
            return;
        }
        float[] degs = {-90, -45, 0, 45, 90};
        int i = Math.max(-2, Math.min(2, t)) + 2;
        one(c, cx, cy, size, degs[i], p);
    }

    /**
     * Flecha gruesa (mismo peso visual que cifras en negrita) con un halo suave del color del
     * fondo para leerse sobre cualquier imagen. trend -3..3; dobles para ±3.
     */
    public static void trendArrowBold(Canvas c, float cx, float cy, float size, Integer trend, int color, int halo) {
        if (trend == null) return;
        int t = trend;
        float[] cs, ds;
        if (t == 3 || t == -3) {
            float deg = t > 0 ? 90 : -90;
            cs = new float[]{cx - size * 0.24f, cx + size * 0.24f};
            ds = new float[]{deg, deg};
        } else {
            float[] degs = {-90, -45, 0, 45, 90};
            cs = new float[]{cx};
            ds = new float[]{degs[Math.max(-2, Math.min(2, t)) + 2]};
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeJoin(Paint.Join.ROUND);
        float largo = (t == 3 || t == -3) ? size * 0.95f : size;
        p.setColor((0x8C << 24) | (halo & 0xFFFFFF));             // halo: ~55 % del color del vidrio
        for (int i = 0; i < cs.length; i++) bold(c, cs[i], cy, largo, ds[i], p, size * 0.10f);
        p.setColor(color);
        for (int i = 0; i < cs.length; i++) bold(c, cs[i], cy, largo, ds[i], p, 0);
    }

    private static void bold(Canvas c, float cx, float cy, float len, float deg, Paint p, float extra) {
        double a = Math.toRadians(deg);
        float dx = (float) Math.cos(a), dy = (float) -Math.sin(a);
        float tipX = cx + dx * len / 2, tipY = cy + dy * len / 2;
        float tailX = cx - dx * len / 2, tailY = cy - dy * len / 2;
        float head = len * 0.48f;
        float baseX = tipX - dx * head, baseY = tipY - dy * head;
        float px = -dy, py = dx;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(len * 0.24f + extra * 2);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(tailX, tailY, baseX + dx * len * 0.05f, baseY + dy * len * 0.05f, p);
        Path path = new Path();
        float w = len * 0.36f;
        path.moveTo(tipX, tipY);
        path.lineTo(baseX + px * w, baseY + py * w);
        path.lineTo(baseX - px * w, baseY - py * w);
        path.close();
        if (extra > 0) {
            p.setStrokeWidth(extra * 2);
            p.setStyle(Paint.Style.FILL_AND_STROKE);
        } else {
            p.setStyle(Paint.Style.FILL);
        }
        c.drawPath(path, p);
    }

    private static void one(Canvas c, float cx, float cy, float len, float deg, Paint p) {
        double a = Math.toRadians(deg);
        float dx = (float) Math.cos(a), dy = (float) -Math.sin(a);
        float tipX = cx + dx * len / 2, tipY = cy + dy * len / 2;
        float tailX = cx - dx * len / 2, tailY = cy - dy * len / 2;
        float head = len * 0.42f;
        float baseX = tipX - dx * head, baseY = tipY - dy * head;
        float px = -dy, py = dx;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(len * 0.16f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(tailX, tailY, baseX + dx * 2, baseY + dy * 2, p);
        p.setStyle(Paint.Style.FILL);
        Path path = new Path();
        float w = len * 0.30f;
        path.moveTo(tipX, tipY);
        path.lineTo(baseX + px * w, baseY + py * w);
        path.lineTo(baseX - px * w, baseY - py * w);
        path.close();
        c.drawPath(path, p);
    }

    /** Bitmap blanco con el número, para Icon.createWithBitmap en la barra de estado. */
    public static Bitmap numberIcon(String text, float density) {
        int size = Math.max(24, Math.round(24 * density));
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        p.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        float ts = size * (text.length() >= 3 ? 0.78f : 0.95f);
        p.setTextSize(ts);
        float w = p.measureText(text);
        if (w > size * 0.98f) {
            ts = ts * (size * 0.98f) / w;
            p.setTextSize(ts);
        }
        Paint.FontMetrics fm = p.getFontMetrics();
        float y = size / 2f - (fm.ascent + fm.descent) / 2f;
        c.drawText(text, size / 2f, y, p);
        return b;
    }
}
