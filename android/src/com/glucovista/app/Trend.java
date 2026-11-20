package com.glucovista.app;

/**
 * Tendencias normalizadas: -3 baja muy rápido ... 0 estable ... 3 sube muy rápido.
 * null = desconocida (no se dibuja flecha).
 */
public final class Trend {
    private Trend() {}

    /** LibreLinkUp TrendArrow 1..5. LibreLinkUp no tiene flechas dobles. */
    public static Integer fromLibre(Double arrow) {
        if (arrow == null) return null;
        double a = arrow;
        if (a != Math.rint(a)) return null;
        switch ((int) a) {
            case 1: return -2;
            case 2: return -1;
            case 3: return 0;
            case 4: return 1;
            case 5: return 2;
            default: return null;
        }
    }

    /** Nightscout "direction". */
    public static Integer fromNightscout(String dir) {
        if (dir == null) return null;
        String d = dir.trim();
        if (d.equals("DoubleUp")) return 3;
        if (d.equals("SingleUp")) return 2;
        if (d.equals("FortyFiveUp")) return 1;
        if (d.equals("Flat")) return 0;
        if (d.equals("FortyFiveDown")) return -1;
        if (d.equals("SingleDown")) return -2;
        if (d.equals("DoubleDown")) return -3;
        return null;
    }

    public static String arrow(Integer t) {
        if (t == null) return "";
        switch (t) {
            case -3: return "⇊"; // ⇊
            case -2: return "↓"; // ↓
            case -1: return "↘"; // ↘
            case 0: return "→";  // →
            case 1: return "↗";  // ↗
            case 2: return "↑";  // ↑
            case 3: return "⇈";  // ⇈
            default: return "";
        }
    }

    public static String label(Integer t) {
        if (t == null) return "tendencia desconocida";
        switch (t) {
            case -3: return "bajando muy rápido";
            case -2: return "bajando";
            case -1: return "bajando lento";
            case 0: return "estable";
            case 1: return "subiendo lento";
            case 2: return "subiendo";
            case 3: return "subiendo muy rápido";
            default: return "tendencia desconocida";
        }
    }
}
