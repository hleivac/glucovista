package com.glucovista.app;

/**
 * Datos simulados (sin cuenta) para probar la interfaz. Determinista según la hora.
 * Escenarios: rango, baja, urgbaja, alta, urgalta, sindatos, ciclo (rota cada minuto).
 */
public final class Demo {
    private Demo() {}

    static final String[] CYCLE = {"rango", "alta", "urgalta", "rango", "baja", "urgbaja", "sindatos"};

    public static String effectiveScenario(String sc, long now) {
        if ("ciclo".equals(sc)) return CYCLE[(int) ((now / 60) % CYCLE.length)];
        for (String s : Settings.SCENARIOS) if (s.equals(sc)) return sc;
        return "rango";
    }

    public static Reading generate(String scenario, long now) {
        String sc = effectiveScenario(scenario, now);
        int target; int trend;
        long last = now - (now % 60);           // lectura del minuto en curso
        if ("baja".equals(sc)) { target = 63; trend = -1; }
        else if ("urgbaja".equals(sc)) { target = 49; trend = -2; }
        else if ("alta".equals(sc)) { target = 214; trend = 1; }
        else if ("urgalta".equals(sc)) { target = 292; trend = 2; }
        else if ("sindatos".equals(sc)) { target = 131; trend = 0; last = now - 38 * 60; }
        else { target = 112; trend = 0; }

        int minute = (int) ((now / 60) % 1000);
        int current = target + (int) Math.round(2.5 * Math.sin(minute * 0.9));

        Reading r = new Reading();
        r.ok = true;
        r.source = "demo";
        r.patient = "Paciente de prueba";
        r.fetchedAt = now;
        r.mgdl = current;
        r.trend = trend;
        r.time = last;
        long step = 300;
        long start = last - 12 * 3600;
        start -= start % step;
        for (long t = start; t < last; t += step) {
            double h = t / 3600.0;   // continuo (sin saltos a medianoche)
            double base = 132 + 48 * Math.sin(h / 24.0 * 2 * Math.PI * 2.3) + 18 * Math.sin(h * 1.7) + 6 * Math.sin(h * 7.1);
            double k = (last - t) / 5400.0;      // últimos 90 min se acercan al valor actual
            double near = current - trend * 7.0 * ((last - t) / 900.0);   // pendiente según la tendencia
            double v = k >= 1 ? base : base * k + near * (1 - k);
            r.history.add(new long[]{t, Math.max(40, Math.min(400, Math.round(v)))});
        }
        r.history.add(new long[]{last, current});
        r.normalizeHistory();
        return r;
    }
}
