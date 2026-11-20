package com.glucovista.app;

/**
 * Sonidos de alerta generados por la app (sin archivos de audio de terceros).
 * PCM 16 bits mono. Puro: se prueba en el host.
 * - insistente: pitidos agudos alternados, rápidos (urgentes)
 * - suave:      dos notas tranquilas con entrada y salida suaves (baja / alta)
 * - campana:    tres notas descendentes que se apagan (sin datos)
 * - caida:      barrido descendente, dos veces (caída rápida)
 * - aviso:      dos pitidos cortos
 */
public final class ToneSynth {
    private ToneSynth() {}

    public static final int TASA = 22050;

    /** {frecuencia inicial Hz, frecuencia final Hz, duración ms, forma (0 plano, 1 campana)}; frecuencia 0 = silencio. */
    static int[][] patron(String nombre) {
        if ("suave".equals(nombre)) return new int[][]{{660, 660, 380, 2}, {0, 0, 140, 0}, {880, 880, 520, 2}};
        if ("campana".equals(nombre)) return new int[][]{{988, 988, 520, 1}, {784, 784, 520, 1}, {659, 659, 900, 1}};
        if ("caida".equals(nombre)) return new int[][]{{1250, 520, 650, 0}, {0, 0, 220, 0}, {1250, 520, 650, 0}};
        if ("aviso".equals(nombre)) return new int[][]{{880, 880, 180, 0}, {0, 0, 110, 0}, {880, 880, 180, 0}};
        int[][] p = new int[18][];
        for (int i = 0; i < 4; i++) {           // insistente
            p[i * 4] = new int[]{1047, 1047, 140, 0};
            p[i * 4 + 1] = new int[]{0, 0, 60, 0};
            p[i * 4 + 2] = new int[]{1397, 1397, 140, 0};
            p[i * 4 + 3] = new int[]{0, 0, 60, 0};
        }
        p[16] = new int[]{0, 0, 250, 0};
        p[17] = new int[]{1568, 1568, 260, 0};
        return p;
    }

    /** Genera el sonido. volumen 0..100 (además el usuario controla el volumen de alarma del equipo). */
    public static short[] generar(String nombre, int volumen) {
        int[][] p = patron(nombre);
        int total = 0;
        for (int[] seg : p) total += seg[2] * TASA / 1000;
        short[] out = new short[total];
        double amp = 32767 * 0.85 * Math.max(0, Math.min(100, volumen)) / 100.0;
        int pos = 0;
        double fase = 0;
        for (int[] seg : p) {
            int n = seg[2] * TASA / 1000;
            int fade = Math.min(n / 4, TASA * 6 / 1000);    // 6 ms de entrada/salida: sin chasquidos
            for (int i = 0; i < n; i++) {
                double v = 0;
                if (seg[0] > 0) {
                    double f = seg[0] + (seg[1] - seg[0]) * (i / (double) n);
                    fase += 2 * Math.PI * f / TASA;
                    double env = 1;
                    if (i < fade) env = i / (double) fade;
                    else if (i > n - fade) env = (n - i) / (double) fade;
                    if (seg[3] == 1) env *= Math.exp(-3.0 * i / n);                         // campana
                    else if (seg[3] == 2) env *= Math.sin(Math.PI * i / n);                  // suave
                    v = Math.sin(fase) * 0.8 + Math.sin(2 * fase) * 0.2;                     // un poco de brillo
                    v *= env;
                }
                out[pos++] = (short) Math.round(v * amp);
            }
        }
        return out;
    }

    public static int duracionMs(String nombre) {
        int t = 0;
        for (int[] seg : patron(nombre)) t += seg[2];
        return t;
    }
}
