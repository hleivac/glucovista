package com.glucovista.app;

/**
 * Esquema de la ventana flotante (puro, probado en el host): {fondo, valor, texto, borde}.
 * Respeta la paleta elegida, el modo claro/oscuro y el alto contraste (mismos tonos que la web).
 */
public final class GlucoseViewScheme {
    private GlucoseViewScheme() {}

    public static int[] of(int state, Settings s, boolean oscuro) {
        int seed = Apariencia.semilla(state, s);
        boolean viejo = state == Ranges.STALE;
        double c = viejo ? 4 : Apariencia.croma(s);
        if (s.highContrast) {
            int fondo = oscuro ? 0xFF000000 : 0xFFFFFFFF, texto = oscuro ? 0xFFFFFFFF : 0xFF000000;
            int acento = viejo ? texto : Tonal.tone(seed, oscuro ? 85 : 28, c);
            return new int[]{fondo, acento, texto, acento};
        }
        if (oscuro) {
            if (viejo) return new int[]{Tonal.tone(seed, 24, 4), Tonal.tone(seed, 70, 4), Tonal.tone(seed, 88, 6), 0};
            return new int[]{Tonal.tone(seed, 30, c), Tonal.tone(seed, 92, c), Tonal.tone(seed, 82, Math.min(c, 22)), 0};
        }
        if (viejo) return new int[]{Tonal.tone(seed, 90, 4), Tonal.tone(seed, 40, 4), Tonal.tone(seed, 20, 6), 0};
        return new int[]{Tonal.tone(seed, 90, c), Tonal.tone(seed, 10, c), Tonal.tone(seed, 25, Math.min(c, 22)), 0};
    }

    /** Compatibilidad: paleta estándar, oscuro, sin alto contraste. */
    public static int[] of(int state) { return of(state, new Settings(), true); }
}
