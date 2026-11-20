package com.glucovista.app;

/**
 * Clasificación por rangos y paleta común (misma que app.css de la interfaz web).
 */
public final class Ranges {
    private Ranges() {}

    public static final int URG_LOW = 0, LOW = 1, IN_RANGE = 2, HIGH = 3, URG_HIGH = 4, STALE = 5;

    // ARGB. Deben coincidir con las variables --r-* de app.css.
    public static final int[] COLORS = {
            0xFFFF4D6A, // urgente baja: rojo
            0xFFFF9F45, // baja: naranja
            0xFF3DDC97, // en rango: verde menta
            0xFFFFD84D, // alta: amarillo
            0xFFC48BFF, // urgente alta: violeta
            0xFF8C95A8  // sin datos recientes: gris
    };
    public static final String[] LABELS = {"URGENTE BAJA", "BAJA", "EN RANGO", "ALTA", "URGENTE ALTA", "SIN DATOS RECIENTES"};
    public static final String[] SHORT = {"Urgente baja", "Baja", "En rango", "Alta", "Urgente alta", "Sin datos recientes"};

    public static int classify(int mgdl, Settings s) {
        if (mgdl <= s.urgLow) return URG_LOW;
        if (mgdl < s.low) return LOW;
        if (mgdl >= s.urgHigh) return URG_HIGH;
        if (mgdl > s.high) return HIGH;
        return IN_RANGE;
    }

    /** Estado para mostrar: STALE si la lectura no es vigente. */
    public static int stateOf(Reading r, Settings s, long now) {
        if (r == null || !r.isFresh(now, s.staleMin)) return STALE;
        return classify(r.mgdl, s);
    }

    /** "ahora", "hace 1 min", "hace 3 h 10 min"... */
    public static String ageText(Integer min) {
        if (min == null) return "hora desconocida";
        if (min <= 0) return "ahora";
        if (min < 60) return "hace " + min + " min";
        int h = min / 60, m = min % 60;
        if (h >= 48) return "hace " + (h / 24) + " días";
        return "hace " + h + " h" + (m > 0 ? " " + m + " min" : "");
    }
}
