package com.glucovista.app;

import java.util.Map;

/**
 * Decisión de alertas (pura, probada en el host). Se llama en cada lectura (≈1/min).
 * - Episodios con histéresis: se entra al cruzar el límite y se sale solo al alejarse
 *   HISTERESIS mg/dL, para no sonar una y otra vez en el borde.
 * - Repetición: al entrar suena; mientras siga el episodio vuelve a sonar cada N minutos
 *   (urgente baja: 5 min por defecto; las demás: 30).
 * - Silenciar/posponer: nada suena hasta la hora indicada.
 * - «Entendido»: calla las alertas activas hasta que termine su episodio (si la glucosa vuelve
 *   a cruzar el límite, es un episodio nuevo y suena). Urgente baja es la excepción: si sigue
 *   activa ENTENDIDO_UB_S después, vuelve a sonar, para que no quede olvidada de madrugada.
 * - Horario de silencio: calla todo salvo urgente baja.
 * - Con dato viejo no se evalúan los valores (no se alerta con información vieja);
 *   para eso existe la alerta «sin datos».
 */
public final class AlertEngine {
    private AlertEngine() {}

    public static final String[] TIPOS = {"ub", "b", "a", "ua", "sindatos", "caida"};
    public static final String[] NOMBRES = {"Urgente baja", "Baja", "Alta", "Urgente alta", "Sin datos", "Caída rápida"};
    public static final int UB = 0, B = 1, A = 2, UA = 3, SIN = 4, CAIDA = 5;
    /** Orden de importancia (la primera activa es la que se muestra y suena). */
    public static final int[] PRIORIDAD = {UB, UA, SIN, CAIDA, B, A};
    public static final int HISTERESIS = 5;
    /** «Entendido» en urgente baja dura como máximo esto; después vuelve a sonar si sigue baja. */
    public static final long ENTENDIDO_UB_S = 30 * 60L;

    /** Estado persistente entre lecturas. */
    public static final class Estado {
        public final boolean[] activa = new boolean[6];
        public final long[] desde = new long[6];
        public final long[] ultimo = new long[6];   // última vez que sonó (0 = aún no en este episodio)
        public final long[] entendido = new long[6]; // hora del «Entendido» en este episodio (0 = no)
        public long silenciadoHasta;
        public long ultimaFresca;                    // hora de la última lectura vigente
        public long inicio;                          // primera evaluación (para «sin datos» sin ninguna lectura)

        public static Estado cargar(KeyValue kv) {
            Estado e = new Estado();
            Map<String, Object> m = Json.obj(Json.tryParse(kv.get("estado", "{}")));
            if (m == null) return e;
            for (int i = 0; i < 6; i++) {
                Map<String, Object> t = Json.obj(m, TIPOS[i]);
                if (t == null) continue;
                e.activa[i] = Json.bool(t, "activa");
                e.desde[i] = largo(Json.num(t, "desde"));
                e.ultimo[i] = largo(Json.num(t, "ultimo"));
                e.entendido[i] = largo(Json.num(t, "entendido"));
            }
            e.silenciadoHasta = largo(Json.num(m, "silenciadoHasta"));
            e.ultimaFresca = largo(Json.num(m, "ultimaFresca"));
            e.inicio = largo(Json.num(m, "inicio"));
            return e;
        }

        public void guardar(KeyValue kv) {
            Map<String, Object> m = Json.map();
            for (int i = 0; i < 6; i++) {
                Map<String, Object> t = Json.map();
                t.put("activa", activa[i]);
                t.put("desde", desde[i]);
                t.put("ultimo", ultimo[i]);
                t.put("entendido", entendido[i]);
                m.put(TIPOS[i], t);
            }
            m.put("silenciadoHasta", silenciadoHasta);
            m.put("ultimaFresca", ultimaFresca);
            m.put("inicio", inicio);
            kv.put("estado", Json.write(m));
        }

        private static long largo(Double d) { return d == null ? 0 : d.longValue(); }
    }

    /** Resultado de una evaluación. */
    public static final class Decision {
        public int sonar = -1;        // tipo que debe sonar ahora (-1 = ninguno)
        public int principal = -1;    // alerta activa más importante (para mostrar)
        public boolean silenciada;    // la principal está silenciada (posposición u horario)
        public boolean entendida;     // la principal ya fue reconocida con «Entendido»
        public long entendidaHasta;   // urgente baja: hasta cuándo dura el «Entendido» (0 = hasta que termine)
        public long silenciadoHasta;
        public String mensaje = "";
        public final boolean[] activas = new boolean[6];
    }

    /** Un silencio nunca dura más de 4 h (lo máximo que ofrece la interfaz es 60 min). */
    static final long MAX_SILENCIO_S = 240 * 60L;

    public static Decision evaluar(Settings s, Reading r, long ahora, int minutoDelDia, Estado e) {
        // Relojes que retroceden o estados guardados absurdos no deben bloquear ni retrasar avisos.
        if (e.inicio == 0 || e.inicio > ahora) e.inicio = ahora;
        if (e.ultimaFresca > ahora) e.ultimaFresca = ahora;
        if (e.silenciadoHasta > ahora + MAX_SILENCIO_S) e.silenciadoHasta = 0;
        for (int t = 0; t < 6; t++) {
            if (e.ultimo[t] > ahora) e.ultimo[t] = 0;
            if (e.entendido[t] > ahora) e.entendido[t] = 0;   // ante la duda, vuelve a sonar
        }
        // Solo una lectura vigente y con valor dentro del rango físico cuenta (isFresh lo exige):
        // NaN, valores fuera de rango, fechas futuras o viejas nunca disparan alertas de valor.
        boolean fresca = r != null && r.isFresh(ahora, s.staleMin) && Reading.mgdlValido(r.mgdl);
        if (fresca) e.ultimaFresca = Math.max(e.ultimaFresca, Math.min(r.time, ahora));

        // Sin datos: desde la última lectura vigente (o desde que se empezó a vigilar).
        // Sin fuente configurada no hay nada que vigilar: la cuenta empieza al configurar.
        boolean vigila = Settings.SOURCES.contains(s.source);
        if (!vigila) { e.inicio = ahora; e.ultimaFresca = 0; }
        long ref = e.ultimaFresca > 0 ? e.ultimaFresca : e.inicio;
        poner(e, SIN, vigila && s.alertOn[SIN] && !fresca && ahora - ref >= s.alertNoDataMin * 60L, ahora);

        if (fresca) {
            int v = r.mgdl;
            boolean ub = e.activa[UB] ? v <= s.urgLow + HISTERESIS : v <= s.urgLow;
            boolean b = !ub && (e.activa[B] ? v < s.low + HISTERESIS : v < s.low);
            boolean ua = e.activa[UA] ? v >= s.urgHigh - HISTERESIS : v >= s.urgHigh;
            boolean a = !ua && (e.activa[A] ? v > s.high - HISTERESIS : v > s.high);
            boolean caida = r.trend != null && (e.activa[CAIDA] ? r.trend <= -1 : r.trend <= -2);
            poner(e, UB, s.alertOn[UB] && ub, ahora);
            poner(e, B, s.alertOn[B] && b, ahora);
            poner(e, UA, s.alertOn[UA] && ua, ahora);
            poner(e, A, s.alertOn[A] && a, ahora);
            poner(e, CAIDA, s.alertOn[CAIDA] && caida, ahora);
        } else {
            // Con dato viejo los episodios de valor quedan congelados y no suenan.
            for (int t : new int[]{UB, B, A, UA, CAIDA}) if (!s.alertOn[t]) poner(e, t, false, ahora);
        }

        Decision d = new Decision();
        d.silenciadoHasta = e.silenciadoHasta;
        boolean pospuesto = ahora < e.silenciadoHasta;
        boolean horario = s.alertQuiet && enHorario(minutoDelDia, s.alertQuietFrom, s.alertQuietTo);
        for (int t : PRIORIDAD) {
            if (!e.activa[t]) continue;
            if (t != SIN && !fresca) continue;          // no alertar valores con dato viejo
            d.activas[t] = true;
            boolean ent = entendidaVigente(e, t, ahora);
            boolean callada = pospuesto || (horario && t != UB) || ent;
            if (d.principal < 0) {
                d.principal = t;
                d.silenciada = pospuesto || (horario && t != UB);
                d.entendida = ent;
                d.entendidaHasta = ent && t == UB ? e.entendido[t] + ENTENDIDO_UB_S : 0;
            }
            boolean toca = e.ultimo[t] == 0 || ahora - e.ultimo[t] >= s.alertRepeat[t] * 60L;
            if (toca && !callada && d.sonar < 0) d.sonar = t;
        }
        // Un solo sonido cubre todas las alertas que tocaban ahora (no se encadenan avisos).
        if (d.sonar >= 0) {
            for (int t = 0; t < 6; t++) {
                if (d.activas[t] && (e.ultimo[t] == 0 || ahora - e.ultimo[t] >= s.alertRepeat[t] * 60L)) e.ultimo[t] = ahora;
            }
        }
        if (d.principal >= 0) d.mensaje = mensaje(d.principal, s, r, ahora, e);
        return d;
    }

    /** Posponer todas las alertas. */
    public static void silenciar(Estado e, long ahora, int minutos) {
        e.silenciadoHasta = ahora + minutos * 60L;
    }

    public static void reanudar(Estado e) { e.silenciadoHasta = 0; }

    /** «Entendido»: reconoce las alertas activas ahora (las que empiecen después sonarán). */
    public static void entendido(Estado e, long ahora) {
        for (int t = 0; t < 6; t++) if (e.activa[t]) e.entendido[t] = ahora;
    }

    static boolean entendidaVigente(Estado e, int t, long ahora) {
        if (e.entendido[t] <= 0) return false;
        return t != UB || ahora - e.entendido[t] < ENTENDIDO_UB_S;
    }

    static void poner(Estado e, int t, boolean activa, long ahora) {
        if (activa && !e.activa[t]) {
            e.activa[t] = true;
            e.desde[t] = ahora;
            e.ultimo[t] = 0;        // suena al entrar
            e.entendido[t] = 0;
        } else if (!activa && e.activa[t]) {
            e.activa[t] = false;
            e.desde[t] = 0;
            e.ultimo[t] = 0;
            e.entendido[t] = 0;
        }
    }

    public static boolean enHorario(int minuto, String desde, String hasta) {
        int a = Apariencia.minutos(desde, 23 * 60), b = Apariencia.minutos(hasta, 7 * 60);
        if (a == b) return false;
        return a < b ? (minuto >= a && minuto < b) : (minuto >= a || minuto < b);
    }

    static String mensaje(int t, Settings s, Reading r, long ahora, Estado e) {
        if (t == SIN) {
            long ref = e.ultimaFresca > 0 ? e.ultimaFresca : e.inicio;
            return "Sin datos hace " + Math.max(0, (ahora - ref) / 60) + " min";
        }
        String v = r == null || r.mgdl == null ? "" : ": " + Apariencia.textoValor(r.mgdl, s.units) + " " + Apariencia.nombreUnidad(s.units);
        String flecha = r == null ? "" : Trend.arrow(r.trend);
        return NOMBRES[t] + v + (flecha.length() > 0 ? " " + flecha : "");
    }

    /** Rango a usar para el color de la alerta en la interfaz. */
    public static String colorDe(int t, Reading r, Settings s) {
        switch (t) {
            case UB: return "ub";
            case B: return "b";
            case A: return "a";
            case UA: return "ua";
            case SIN: return "viejo";
            default:
                if (r == null || r.mgdl == null) return "viejo";
                return new String[]{"ub", "b", "ok", "a", "ua"}[Ranges.classify(r.mgdl, s)];
        }
    }
}
