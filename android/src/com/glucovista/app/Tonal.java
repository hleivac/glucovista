package com.glucovista.app;

/**
 * Tonos al estilo Material You a partir de un color semilla.
 * "Tono" = luminosidad L* de CIELAB (0 negro .. 100 blanco), como en el sistema HCT de Material 3;
 * el matiz y el croma se conservan y el croma se reduce si el color queda fuera de sRGB.
 * Mismo algoritmo que la interfaz web (app.js), para que la ventana flotante combine con la app.
 */
public final class Tonal {
    private Tonal() {}

    /** Color ARGB con el matiz de la semilla, el tono pedido y como máximo el croma indicado. */
    public static int tone(int seedArgb, double tone, double maxChroma) {
        double[] lch = lch(seedArgb);
        double c = Math.min(lch[1], maxChroma);
        return fromLch(tone, c, lch[2]);
    }

    public static double[] lch(int argb) {
        double[] lab = lab(argb);
        double c = Math.hypot(lab[1], lab[2]);
        double h = Math.toDegrees(Math.atan2(lab[2], lab[1]));
        if (h < 0) h += 360;
        return new double[]{lab[0], c, h};
    }

    public static double[] lab(int argb) {
        double r = lin(((argb >> 16) & 255) / 255.0), g = lin(((argb >> 8) & 255) / 255.0), b = lin((argb & 255) / 255.0);
        double x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047;
        double y = (0.2126729 * r + 0.7151522 * g + 0.0721750 * b);
        double z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883;
        double fx = f(x), fy = f(y), fz = f(z);
        return new double[]{116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)};
    }

    /** Desde LCh; baja el croma (búsqueda binaria) hasta que el color quepa en sRGB. */
    public static int fromLch(double l, double c, double h) {
        int ok = toArgb(l, 0, h, true);
        if (inGamut(l, c, h)) return toArgb(l, c, h, true);
        double lo = 0, hi = c;
        for (int i = 0; i < 24; i++) {
            double mid = (lo + hi) / 2;
            if (inGamut(l, mid, h)) { lo = mid; ok = toArgb(l, mid, h, true); } else hi = mid;
        }
        return ok;
    }

    /** Luminancia relativa WCAG. */
    public static double luminance(int argb) {
        return 0.2126 * lin(((argb >> 16) & 255) / 255.0) + 0.7152 * lin(((argb >> 8) & 255) / 255.0) + 0.0722 * lin((argb & 255) / 255.0);
    }

    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    // ------------------------------------------------------------------
    private static boolean inGamut(double l, double c, double h) {
        double[] rgb = rgbLinear(l, c, h);
        for (double v : rgb) if (v < -0.0001 || v > 1.0001) return false;
        return true;
    }

    private static double[] rgbLinear(double l, double c, double h) {
        double a = c * Math.cos(Math.toRadians(h)), b = c * Math.sin(Math.toRadians(h));
        double fy = (l + 16) / 116, fx = fy + a / 500, fz = fy - b / 200;
        double x = finv(fx) * 0.95047, y = finv(fy), z = finv(fz) * 1.08883;
        return new double[]{
                3.2404542 * x - 1.5371385 * y - 0.4985314 * z,
                -0.9692660 * x + 1.8760108 * y + 0.0415560 * z,
                0.0556434 * x - 0.2040259 * y + 1.0572252 * z};
    }

    private static int toArgb(double l, double c, double h, boolean clamp) {
        double[] rgb = rgbLinear(l, c, h);
        int out = 0xFF000000;
        for (int i = 0; i < 3; i++) {
            double v = Math.max(0, Math.min(1, rgb[i]));
            int n = (int) Math.round(gam(v) * 255);
            out |= Math.max(0, Math.min(255, n)) << (16 - 8 * i);
        }
        return out;
    }

    private static double lin(double v) { return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }
    private static double gam(double v) { return v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055; }
    private static double f(double t) { return t > 216.0 / 24389 ? Math.cbrt(t) : (24389.0 / 27 * t + 16) / 116; }
    private static double finv(double t) { double t3 = t * t * t; return t3 > 216.0 / 24389 ? t3 : (116 * t - 16) / (24389.0 / 27); }
}
