package com.glucovista.app;

/**
 * Textos de los widgets (puros, sin Android, para probarlos): delta de 5 minutos con el mismo
 * criterio que la interfaz (app.js deltaDe/textoDelta), primer nombre y líneas de estado.
 */
public final class WidgetTexto {
    private WidgetTexto() {}

    /** Cambio en 5 min (mg/dL), interpolado con la lectura más cercana a 5 min antes (entre 2,5 y 10 min); null si no hay. */
    public static Double delta5(Reading r) {
        if (r == null || r.mgdl == null || r.time == null) return null;
        long objetivo = r.time - 300;
        long[] mejor = null;
        for (long[] p : r.history) {
            long dt = r.time - p[0];
            if (dt < 150 || dt > 600) continue;
            if (mejor == null || Math.abs(p[0] - objetivo) < Math.abs(mejor[0] - objetivo)) mejor = p;
        }
        if (mejor == null) return null;
        double d = (r.mgdl - mejor[1]) * 300.0 / (r.time - mejor[0]);
        return Math.abs(d) > 100 ? null : d;
    }

    /** "+4", "−4", "±0" (mg/dL) o "+0,2" (mmol/L); "" si no hay delta. */
    public static String textoDelta(Double d, String unidad) {
        if (d == null || d.isNaN()) return "";
        boolean mmol = "mmol".equals(unidad);
        String s;
        double v;
        if (mmol) {
            v = d / 18.0182;
            long x = Math.round(Math.abs(v) * 10);
            s = (x / 10) + "," + (x % 10);
        } else {
            v = Math.round(d);
            s = String.valueOf(Math.abs((long) v));
        }
        if ("0".equals(s) || "0,0".equals(s)) return "\u00B10";
        return (v > 0 ? "+" : "\u2212") + s;
    }

    public static String primerNombre(String n) {
        if (n == null) return "";
        String t = n.trim();
        int i = t.indexOf(' ');
        return i > 0 ? t.substring(0, i) : t;
    }

    /** Edad corta para la cabecera: "ahora", "4 min", "2 h". */
    public static String edadCorta(Reading r, long now) {
        Integer m = r == null ? null : r.ageMinutes(now);
        if (m == null) return "";
        if (m <= 0) return "ahora";
        return m < 60 ? m + " min" : (m / 60) + " h";
    }

    static boolean urgente(int estado) { return estado == Ranges.URG_LOW || estado == Ranges.URG_HIGH; }

    /**
     * Cabecera como el diseño: {izquierda, derecha}. Chico: "Trini" · "1 min"; con gráfico: "Trini · 18:57".
     * En urgente dice el rango ("URGENTE BAJA") y con dato viejo "Sin datos".
     */
    public static String[] cabecera(Reading r, int estado, long now, String nombre, String hora, boolean grafico) {
        boolean hay = r != null && Reading.mgdlValido(r.mgdl);
        if (!hay || estado == Ranges.STALE) return new String[]{"Sin datos", ""};
        if (urgente(estado)) return new String[]{Ranges.LABELS[estado], ""};
        if (grafico) return new String[]{hora.length() > 0 ? nombre + " \u00B7 " + hora : nombre, ""};
        return new String[]{nombre, edadCorta(r, now)};
    }

    /**
     * Línea inferior como el diseño. Chico: "−4 · en rango"; con gráfico: "mg/dL · −4";
     * urgente: "−9 · hace 1 min"; dato viejo: "hace 24 min".
     */
    public static String pie(Reading r, int estado, long now, String unidad, boolean grafico) {
        String[] ln = VentanaFlotante.lineas(r, estado, now);
        if (r == null || !Reading.mgdlValido(r.mgdl) || estado == Ranges.STALE) return ln[1];
        String d = textoDelta(delta5(r), unidad);
        String base = urgente(estado) ? ln[1] : (grafico ? Apariencia.nombreUnidad(unidad) : ln[0].toLowerCase(java.util.Locale.ROOT));
        if (d.length() == 0) return base;
        return grafico && !urgente(estado) ? base + " \u00B7 " + d : d + " \u00B7 " + base;
    }
}
