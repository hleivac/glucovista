package com.glucovista.app;

/**
 * Apariencia (pura, probada en el host): paletas de rangos, modo claro/oscuro automático y
 * unidades. Mismos valores que web/logica.js (lo comprueba el archivo de control tonos.json).
 */
public final class Apariencia {
    private Apariencia() {}

    public static final int[] ESTANDAR = {0xFFFF4D6A, 0xFFFF9F45, 0xFF3DDC97, 0xFFFFD84D, 0xFFC48BFF};
    /** Basada en Okabe-Ito: apta para deuteranopía, protanopía y tritanopía. */
    public static final int[] DALTONISMO = {0xFFD55E00, 0xFFE69F00, 0xFF009E73, 0xFFF0E442, 0xFFCC79A7};
    public static final int[] PASTEL = {0xFFF28B9B, 0xFFF6B98A, 0xFF8FD9B6, 0xFFF3E19A, 0xFFC9B2F0};
    public static final int NEUTRA = 0xFF8C95A8;
    public static final double MGDL_POR_MMOL = 18.0182;

    /** Semillas de la paleta elegida (la personalizada cae a la estándar si es inválida). */
    public static int[] semillas(Settings s) {
        if ("daltonismo".equals(s.palette)) return DALTONISMO;
        if ("pastel".equals(s.palette)) return PASTEL;
        if ("personalizada".equals(s.palette)) {
            int[] c = parseColores(s.customColors);
            if (c != null) return c;
        }
        return ESTANDAR;
    }

    public static double croma(Settings s) { return "pastel".equals(s.palette) ? 30 : 70; }

    /** Color semilla de un estado (Ranges.*); el dato viejo es neutro. */
    public static int semilla(int estado, Settings s) {
        return estado == Ranges.STALE ? NEUTRA : semillas(s)[estado];
    }

    /** Forma canónica "#RRGGBB,#RRGGBB,..." (sin espacios, mayúsculas) o null si no es válida. */
    public static String normalizarColores(String txt) {
        int[] c = parseColores(txt);
        if (c == null) return null;
        StringBuilder b = new StringBuilder(39);
        for (int i = 0; i < 5; i++) {
            if (i > 0) b.append(',');
            String h = Integer.toHexString(c[i] & 0xFFFFFF).toUpperCase();
            b.append('#');
            for (int k = h.length(); k < 6; k++) b.append('0');
            b.append(h);
        }
        return b.toString();
    }

    /** "#RRGGBB,#RRGGBB,..." (5 colores) -> ARGB, o null si no es válido. */
    public static int[] parseColores(String txt) {
        if (txt == null) return null;
        String[] p = txt.split(",");
        if (p.length != 5) return null;
        int[] out = new int[5];
        for (int i = 0; i < 5; i++) {
            String h = p[i].trim();
            if (!h.matches("^#[0-9A-Fa-f]{6}$")) return null;
            out[i] = 0xFF000000 | Integer.parseInt(h.substring(1), 16);
        }
        return out;
    }

    /**
     * ¿Tema oscuro? Automático: en Android 10+ sigue al sistema (Configuration.uiMode);
     * en Android ≤ 9, por horario (claro entre desde y hasta).
     */
    public static boolean esOscuro(String modo, int sdk, Boolean sistemaOscuro, int minutoDelDia, String claroDesde, String claroHasta) {
        if ("oscuro".equals(modo)) return true;
        if ("claro".equals(modo)) return false;
        if (sdk >= 29 && sistemaOscuro != null) return sistemaOscuro;
        int a = minutos(claroDesde, 7 * 60), b = minutos(claroHasta, 20 * 60);
        boolean claro = a <= b ? (minutoDelDia >= a && minutoDelDia < b) : (minutoDelDia >= a || minutoDelDia < b);
        return !claro;
    }

    static int minutos(String hhmm, int def) {
        if (hhmm == null || !hhmm.matches("^\\d{1,2}:\\d{2}$")) return def;
        String[] p = hhmm.split(":");
        return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
    }

    public static double aMmol(int mg) { return Math.round(mg / MGDL_POR_MMOL * 10) / 10.0; }

    /** "112" o "6,2" (coma decimal). */
    public static String textoValor(Integer mg, String unidad) {
        boolean mmol = "mmol".equals(unidad);
        if (mg == null) return mmol ? "-,-" : "---";
        if (!mmol) return String.valueOf(mg);
        long d = Math.round(aMmol(mg) * 10);
        return (d / 10) + "," + (d % 10);
    }

    public static String nombreUnidad(String unidad) { return "mmol".equals(unidad) ? "mmol/L" : "mg/dL"; }
}
