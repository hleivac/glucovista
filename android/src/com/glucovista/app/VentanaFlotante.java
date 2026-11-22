package com.glucovista.app;

/**
 * Diseño de la ventana flotante (puro, sin Android: se prueba en el host).
 * Tarjeta compacta horizontal de «vidrio» translúcido: valor grande + flecha a la izquierda y
 * una columna de dos líneas (rango y antigüedad) a la derecha. El fondo es casi negro (o casi
 * blanco en modo claro) con la opacidad elegida; el color del rango va en el número, en una
 * barra de acento y en un borde fino a media opacidad. Con alto contraste: fondo opaco y borde grueso.
 * web/logica.js (coloresVentana) implementa lo mismo para la vista previa; un archivo de control
 * generado por web/tools/generar_temas.js asegura que ambos coinciden.
 */
public final class VentanaFlotante {
    private VentanaFlotante() {}

    public static final String[] TAMANOS = {"pequeno", "mediano", "grande"};
    static final float[] ESCALA = {0.8f, 1.0f, 1.3f};
    public static final String[] POSICIONES = {"ar-der", "ar-izq", "ab-der", "ab-izq"};
    public static final int OPACIDAD_MIN = 40, OPACIDAD_MAX = 100, OPACIDAD_DEF = 72;

    // Métricas en dp para el tamaño mediano (se multiplican por la escala del tamaño).
    public static final float ALTO = 56f;          // alto de la tarjeta
    public static final float VALOR = 38f;         // tamaño de letra del número
    public static final float TEXTO = 11.5f;       // tamaño de letra de la columna
    public static final float PAD_IZQ = 8f;        // borde -> barra de acento
    public static final float BARRA = 3f;          // ancho de la barra de acento
    public static final float BARRA_NUM = 8f;      // barra -> número
    public static final float NUM_FLECHA = 4f;     // número -> flecha
    public static final float FLECHA = 0.80f;      // largo (y ancho máximo) de la flecha respecto del alto de las cifras
    public static final float FLECHA_COL = 9f;     // flecha -> columna
    public static final float PAD_DER = 12f;       // columna -> borde
    public static final float RADIO = 16f;         // esquinas
    public static final float INTERLINEA = 1.35f;  // separación entre las dos líneas (× TEXTO)

    /** Tonos (L* de 0 a 100) de cada parte, para modo oscuro y claro. */
    static final int[] OSC = {8, 88, 74, 96, 86, 72, 76};   // vidrio, valor, valor viejo, texto, texto 2, borde, acento
    static final int[] CLA = {98, 32, 40, 10, 24, 52, 46};

    public static int indiceTamano(String t) {
        for (int i = 0; i < TAMANOS.length; i++) if (TAMANOS[i].equals(t)) return i;
        return 1;
    }

    public static float escala(String tamano) { return ESCALA[indiceTamano(tamano)]; }

    public static int opacidad(int pct) { return Math.max(OPACIDAD_MIN, Math.min(OPACIDAD_MAX, pct)); }

    /** Colores ARGB de la tarjeta. */
    public static final class Colores {
        public int fondo;      // con la opacidad elegida (opaco en alto contraste)
        public int borde;      // color del rango a media opacidad (sólido con alerta o alto contraste)
        public float bordeDp;  // grosor del borde
        public boolean bordePunteado;
        public int acento;     // barra vertical
        public int valor;      // número y flecha
        public int texto;      // línea del rango
        public int texto2;     // línea de la antigüedad
        public int sombra;     // sombra/halo del texto (color del vidrio, opaco)
        public int vidrio;     // color del vidrio sin transparencia (lo que hay bajo la sombra)
    }

    /**
     * @param estado   Ranges.URG_LOW..URG_HIGH o Ranges.STALE
     * @param alerta   hay una alerta activa sin silenciar: borde sólido y más grueso
     */
    public static Colores colores(int estado, Settings s, boolean oscuro, boolean alerta) {
        Colores k = new Colores();
        int seed = Apariencia.semilla(estado, s);
        boolean viejo = estado == Ranges.STALE;
        double c = viejo ? 4 : Apariencia.croma(s);
        if (s.highContrast) {
            int fondo = oscuro ? 0xFF000000 : 0xFFFFFFFF, texto = oscuro ? 0xFFFFFFFF : 0xFF000000;
            int acento = viejo ? texto : Tonal.tone(seed, oscuro ? 85 : 28, c);
            k.fondo = fondo; k.vidrio = fondo; k.sombra = fondo;
            k.valor = acento; k.texto = texto; k.texto2 = texto;
            k.acento = acento; k.borde = acento; k.bordeDp = 3f; k.bordePunteado = viejo;
            return k;
        }
        int[] t = oscuro ? OSC : CLA;
        k.vidrio = Tonal.tone(seed, t[0], 4);
        int a = Math.round(opacidad(s.floatOpacity) * 255f / 100f);
        k.fondo = (a << 24) | (k.vidrio & 0xFFFFFF);
        k.sombra = k.vidrio;
        k.valor = viejo ? Tonal.tone(seed, t[2], 4) : Tonal.tone(seed, t[1], c);
        k.texto = Tonal.tone(seed, t[3], 4);
        k.texto2 = Tonal.tone(seed, t[4], 4);
        int borde = Tonal.tone(seed, t[5], c);
        k.borde = alerta ? borde : (0x80 << 24) | (borde & 0xFFFFFF);
        k.bordeDp = alerta ? 2f : 1.25f;
        k.acento = Tonal.tone(seed, t[6], c);
        return k;
    }

    /** Mezcla (en sRGB, como dibuja Android) un color ARGB translúcido sobre un fondo opaco. */
    public static int componer(int argb, int debajo) {
        float a = ((argb >>> 24) & 0xFF) / 255f;
        int r = Math.round(a * ((argb >> 16) & 0xFF) + (1 - a) * ((debajo >> 16) & 0xFF));
        int g = Math.round(a * ((argb >> 8) & 0xFF) + (1 - a) * ((debajo >> 8) & 0xFF));
        int b = Math.round(a * (argb & 0xFF) + (1 - a) * (debajo & 0xFF));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Contraste en el peor caso: el vidrio translúcido sobre blanco o sobre negro. */
    public static double contrastePeor(int texto, int fondoArgb) {
        return Math.min(Tonal.contrast(texto, componer(fondoArgb, 0xFFFFFFFF)),
                Tonal.contrast(texto, componer(fondoArgb, 0xFF000000)));
    }

    /**
     * Margen respecto del borde de la pantalla, en píxeles: {horizontal, vertical}.
     * TV: zona segura de 3,5 % del ancho y 4 % del alto. Teléfono: 3 % del ancho (mínimo 8 dp),
     * 4 % del alto arriba (deja ver la barra de estado) y 6 % abajo (barra de navegación).
     */
    public static int[] margenes(int anchoPx, int altoPx, float density, boolean tv, String posicion) {
        boolean abajo = posicion != null && posicion.startsWith("ab");
        int mx, my;
        if (tv) {
            mx = Math.round(anchoPx * 0.035f);
            my = Math.round(altoPx * 0.04f);
        } else {
            mx = Math.max(Math.round(8 * density), Math.round(anchoPx * 0.03f));
            my = Math.max(Math.round(24 * density), Math.round(altoPx * (abajo ? 0.06f : 0.04f)));
        }
        return new int[]{mx, my};
    }

    public static boolean izquierda(String posicion) { return posicion != null && posicion.endsWith("izq"); }

    public static boolean abajo(String posicion) { return posicion != null && posicion.startsWith("ab"); }

    /** Texto de la columna: {rango, antigüedad}. */
    public static String[] lineas(Reading r, int estado, long now) {
        Integer age = r == null ? null : r.ageMinutes(now);
        if (r == null || !Reading.mgdlValido(r.mgdl)) return new String[]{"Sin datos", r != null && r.error != null ? "sin conexión" : "leyendo…"};
        if (estado == Ranges.STALE) return new String[]{"Sin datos", age == null ? "hora desconocida" : Ranges.ageText(age)};
        return new String[]{Ranges.SHORT[estado], Ranges.ageText(age)};
    }

    /**
     * Ancho de la tarjeta en dp (escala 1) a partir de los anchos medidos del número y de la
     * columna (también en dp, a escala 1): se ajusta al contenido, sin huecos.
     */
    public static float ancho(float anchoNumero, boolean conFlecha, float alturaCifras, float anchoColumna) {
        float w = PAD_IZQ + BARRA + BARRA_NUM + anchoNumero;
        if (conFlecha) w += NUM_FLECHA + alturaCifras * FLECHA;
        return w + FLECHA_COL + anchoColumna + PAD_DER;
    }
}
