package com.glucovista.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Resultado normalizado (mismo contrato JSON que el backend PHP):
 * <pre>
 * { "ok": true, "mgdl": 123, "trend": 1, "arrow": "↗", "trendText": "subiendo lento",
 *   "time": 1763593500, "ageMin": 2, "stale": false, "patient": "Ana",
 *   "source": "llu", "sourceName": "LibreLinkUp", "demo": false,
 *   "history": [ {"t": 1763590000, "v": 118}, ... ],
 *   "error": null, "fetchedAt": 1763593620, "cached": false }
 * </pre>
 * Si ok=false pueden venir igualmente mgdl/time de la última lectura válida
 * (regla 3: conservarla hasta que quede vieja); "error" explica el problema.
 */
public final class Reading {
    public boolean ok;
    public Integer mgdl;
    public Integer trend;
    public Long time;              // epoch s de la lectura; null = hora ilegible
    public String patient = "";
    public String source = "";
    public String error;
    public long fetchedAt;
    public boolean cached;
    public final List<long[]> history = new ArrayList<long[]>();  // {t, v}
    /** LibreLinkUp: inicio del sensor activo (epoch s); null si no viene o no es creíble. */
    public Long sensorStart;
    /** Nightscout (devicestatus reciente): insulina activa (U), carbohidratos activos (g), reservorio (U), batería de la bomba (%). */
    public Double iob, cob, reservoir;
    public Integer pumpBattery;
    /** Hora (epoch s) del estado de la bomba usado; null si no hay. */
    public Long pumpAt;

    /** Rango físico aceptado (mg/dL). */
    public static final int MIN_MGDL = 10, MAX_MGDL = 700;
    /** Tolerancia de reloj: una lectura más de 10 min en el futuro no es confiable. */
    public static final long FUTURO_MAX_S = 600;

    /** true solo si v es un número finito dentro del rango físico (comparación en positivo: NaN da false). */
    public static boolean mgdlValido(Double v) {
        return v != null && v >= MIN_MGDL && v <= MAX_MGDL;
    }

    public static boolean mgdlValido(Integer v) {
        return v != null && v >= MIN_MGDL && v <= MAX_MGDL;
    }

    public static Reading failure(String source, String msg, long now) {
        Reading r = new Reading();
        r.ok = false;
        r.source = source;
        r.error = msg;
        r.fetchedAt = now;
        return r;
    }

    public Reading copy() {
        Reading r = new Reading();
        r.ok = ok; r.mgdl = mgdl; r.trend = trend; r.time = time; r.patient = patient;
        r.source = source; r.error = error; r.fetchedAt = fetchedAt; r.cached = cached;
        r.history.addAll(history);
        r.sensorStart = sensorStart; r.iob = iob; r.cob = cob; r.reservoir = reservoir;
        r.pumpBattery = pumpBattery; r.pumpAt = pumpAt;
        return r;
    }

    /** Minutos desde la lectura (piso). null si no hay hora o está muy en el futuro. */
    public Integer ageMinutes(long nowSec) {
        if (time == null) return null;
        long d = nowSec - time;
        if (d < -FUTURO_MAX_S) return null;  // más de 10 min en el futuro: hora no confiable
        if (d < 0) d = 0;
        return (int) (d / 60);
    }

    /** Regla 1 y 2: vigente solo si hay valor, hay hora legible y no supera N minutos. */
    public boolean isFresh(long nowSec, int staleMin) {
        if (!mgdlValido(mgdl) || time == null) return false;
        long d = nowSec - time;
        if (d < -FUTURO_MAX_S) return false;
        return d <= staleMin * 60L;
    }

    public static String sourceName(String src) {
        if ("llu".equals(src)) return "LibreLinkUp";
        if ("ns".equals(src)) return "Nightscout";
        if ("demo".equals(src)) return "DEMO";
        return "";
    }

    public Map<String, Object> toMap(long nowSec, int staleMin) {
        Map<String, Object> m = Json.map();
        Integer v = mgdlValido(mgdl) ? mgdl : null;   // un valor fuera de rango nunca llega a la interfaz
        m.put("ok", ok && v != null);
        m.put("mgdl", v);
        m.put("trend", trend);
        m.put("arrow", Trend.arrow(trend));
        m.put("trendText", Trend.label(trend));
        m.put("time", time);
        m.put("ageMin", ageMinutes(nowSec));
        m.put("stale", !isFresh(nowSec, staleMin));
        m.put("patient", patient == null ? "" : patient);
        m.put("source", source);
        m.put("sourceName", sourceName(source));
        m.put("demo", "demo".equals(source));
        List<Object> h = new ArrayList<Object>();
        for (long[] p : history) {
            Map<String, Object> pt = Json.map();
            pt.put("t", p[0]);
            pt.put("v", p[1]);
            h.add(pt);
        }
        m.put("history", h);
        m.put("error", (ok && v == null && error == null) ? "La lectura recibida no es válida." : error);
        m.put("fetchedAt", fetchedAt);
        m.put("cached", cached);
        m.put("sensorStart", sensorStart);
        m.put("iob", iob);
        m.put("cob", cob);
        m.put("reservoir", reservoir);
        m.put("pumpBattery", pumpBattery);
        m.put("pumpAt", pumpAt);
        return m;
    }

    public String toJson(long nowSec, int staleMin) {
        return Json.write(toMap(nowSec, staleMin));
    }

    /** Ordena el historial por hora, quita duplicados y lecturas fuera de rango físico. */
    public void normalizeHistory() {
        java.util.Collections.sort(history, new java.util.Comparator<long[]>() {
            @Override public int compare(long[] a, long[] b) { return a[0] < b[0] ? -1 : (a[0] > b[0] ? 1 : 0); }
        });
        List<long[]> out = new ArrayList<long[]>();
        long lastT = Long.MIN_VALUE;
        for (long[] p : history) {
            if (!(p[1] >= MIN_MGDL && p[1] <= MAX_MGDL)) continue;
            if (p[0] == lastT) { out.set(out.size() - 1, p); continue; }
            out.add(p);
            lastT = p[0];
        }
        history.clear();
        history.addAll(out);
    }

    /** Días máximos que se acepta como edad de un sensor (más es un dato incoherente). */
    public static final long SENSOR_MAX_S = 30L * 86400;

    /** Inicio de sensor creíble: no en el futuro (10 min de tolerancia) ni de hace más de 30 días. */
    public static Long sensorStartValido(Double a, long now) {
        if (a == null || !(a > 0)) return null;
        double v = a;
        if (v > 100000000000.0) v /= 1000.0;            // por si llegara en milisegundos
        long t = (long) v;
        if (t > now + FUTURO_MAX_S || now - t > SENSOR_MAX_S) return null;
        return t;
    }

    /** mg/dL desde un objeto de medición (ValueInMgPerDl preferido; Value en mmol/L si es < 35). */
    public static Integer mgdlFrom(Map<String, Object> meas) {
        Double v = Json.num(meas, "ValueInMgPerDl");          // num() ya descarta NaN/Infinity
        if (v == null || !(v > 0)) {
            Double raw = Json.num(meas, "Value");
            if (raw == null || !(raw > 0)) return null;
            v = raw < 35 ? raw * 18.0182 : raw;
        }
        long r = Math.round(v);
        if (!(r >= MIN_MGDL && r <= MAX_MGDL)) return null;
        return (int) r;
    }
}
