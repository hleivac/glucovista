package com.glucovista.app;

/** Esquema tonal M3 de la ventana flotante (puro, probado en el host): {fondo, valor, texto}. */
public final class GlucoseViewScheme {
    private GlucoseViewScheme() {}

    static final int NEUTRAL_SEED = 0xFF8C95A8;

    public static int[] of(int state) {
        if (state == Ranges.STALE) {
            return new int[]{Tonal.tone(NEUTRAL_SEED, 24, 4), Tonal.tone(NEUTRAL_SEED, 70, 4), Tonal.tone(NEUTRAL_SEED, 88, 6)};
        }
        int seed = Ranges.COLORS[state];
        return new int[]{Tonal.tone(seed, 30, 70), Tonal.tone(seed, 92, 70), Tonal.tone(seed, 82, 22)};
    }
}
