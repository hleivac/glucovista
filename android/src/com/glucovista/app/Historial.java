package com.glucovista.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Historial local para los resúmenes (día, noche) y para estimar cuánto dura el reservorio.
 * LibreLinkUp y Nightscout entregan solo las últimas ~12 h: la app guarda lo que va viendo.
 * - Glucosa: 50 h, a lo más un punto cada 4 min.
 * - Reservorio de la bomba: 5 días, un punto cada 30 min o al recargar.
 * Es de una sola persona: si cambia la fuente, la cuenta, el sitio o la persona elegida, se empieza de cero.
 * Viene APAGADO: solo guarda si la persona lo enciende en Ajustes → Historial en este equipo.
 * Apagado no guarda nada y borra lo que hubiera (también lo guardado por la versión de prueba que lo traía encendido).
 * En el equipo va cifrado (SecretKeyValue con las claves SECRETOS). Puro (sin Android) para poder probarlo.
 */
public final class Historial {
    public static final long GLU_S = 50L * 3600, GLU_PASO_S = 240;
    public static final long RES_S = 5L * 86400, RES_PASO_S = 1800;
    static final String K_ID = "hist.id", K_GLU = "hist.glu", K_RES = "hist.res", K_ON = "hist.on";
    /** Claves que se guardan cifradas. */
    public static final String[] SECRETOS = {K_GLU, K_RES};

    private final KeyValue kv;

    public Historial(KeyValue kv) { this.kv = kv; }

    /** Agrega lo que trae una lectura correcta. id identifica la cuenta (Settings.identidad()). */
    public synchronized void agregar(String id, Reading r, long now) {
        if (r == null || !r.ok || id == null) return;
        if (!activo()) { borrarSiHay(); return; }
        if (!id.equals(kv.get(K_ID, null))) {
            borrar();
            kv.put(K_ID, id);
        }
        TreeMap<Long, Long> g = leer(K_GLU);
        for (long[] p : r.history) poner(g, p[0], p[1], now);
        if (r.time != null && r.mgdl != null) poner(g, r.time, r.mgdl, now);
        recortar(g, now - GLU_S);
        kv.put(K_GLU, escribir(g));

        if (r.reservoir != null && r.pumpAt != null && r.reservoir >= 0 && r.reservoir <= 1000
                && r.pumpAt <= now + Reading.FUTURO_MAX_S) {
            TreeMap<Long, Long> res = leer(K_RES);
            long val = Math.round(r.reservoir * 10);           // décimas de unidad
            Map.Entry<Long, Long> u = res.lastEntry();
            boolean nuevo = u == null || (r.pumpAt > u.getKey() && (r.pumpAt - u.getKey() >= RES_PASO_S || val > u.getValue()));
            if (nuevo) res.put(r.pumpAt, val);                 // recarga (sube) se anota al tiro
            recortar(res, now - RES_S);
            kv.put(K_RES, escribir(res));
        }
    }

    /** {"glu":[[t,v],...],"res":[[t,u],...]}: glucosa desde `desde` y reservorio desde `desdeRes` (epoch s). */
    public synchronized Map<String, Object> mapa(long desde, long desdeRes) {
        Map<String, Object> m = Json.map();
        if (!activo()) {
            borrarSiHay();
            m.put("glu", new ArrayList<Object>());
            m.put("res", new ArrayList<Object>());
            return m;
        }
        m.put("glu", lista(leer(K_GLU), desde, 1));
        m.put("res", lista(leer(K_RES), desdeRes, 10));
        return m;
    }

    public synchronized Map<String, Object> mapa(long desde) { return mapa(desde, desde); }

    public synchronized boolean activo() { return "1".equals(kv.get(K_ON, null)); }

    /** Apagado: nada guardado debe quedar ni mostrarse. */
    private void borrarSiHay() {
        if (kv.get(K_GLU, null) != null || kv.get(K_RES, null) != null || kv.get(K_ID, null) != null) borrar();
    }

    /** Apagar borra todo lo guardado; encender empieza de cero. */
    public synchronized void activar(boolean si) {
        if (si) kv.put(K_ON, "1");
        else { borrar(); kv.remove(K_ON); }
    }

    public synchronized void borrar() {
        kv.remove(K_ID);
        kv.remove(K_GLU);
        kv.remove(K_RES);
    }

    // ------------------------------------------------------------------
    private static void poner(TreeMap<Long, Long> g, long t, long v, long now) {
        if (v < Reading.MIN_MGDL || v > Reading.MAX_MGDL || t <= 0 || t > now + Reading.FUTURO_MAX_S) return;
        Long a = g.floorKey(t), b = g.ceilingKey(t);
        if ((a != null && t - a < GLU_PASO_S) || (b != null && b - t < GLU_PASO_S)) return;   // ya hay uno cerca
        g.put(t, v);
    }

    private static void recortar(TreeMap<Long, Long> g, long desde) {
        g.headMap(desde, false).clear();
    }

    private static List<Object> lista(TreeMap<Long, Long> g, long desde, int div) {
        List<Object> out = new ArrayList<Object>();
        for (Map.Entry<Long, Long> e : g.tailMap(desde, true).entrySet()) {
            List<Object> p = new ArrayList<Object>(2);
            p.add(e.getKey());
            if (div == 1) p.add(e.getValue()); else p.add(e.getValue() / (double) div);
            out.add(p);
        }
        return out;
    }

    /** Formato compacto: "t,v;t,v;..." (t en segundos, v entero). Lo ilegible se ignora. */
    private TreeMap<Long, Long> leer(String k) {
        TreeMap<Long, Long> g = new TreeMap<Long, Long>();
        String s = kv.get(k, null);
        if (s == null || s.length() == 0) return g;
        for (String par : s.split(";")) {
            int c = par.indexOf(',');
            if (c <= 0) continue;
            try {
                g.put(Long.parseLong(par.substring(0, c)), Long.parseLong(par.substring(c + 1)));
            } catch (NumberFormatException ignorado) { }
        }
        return g;
    }

    private static String escribir(TreeMap<Long, Long> g) {
        StringBuilder sb = new StringBuilder(g.size() * 14);
        for (Map.Entry<Long, Long> e : g.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.getKey()).append(',').append(e.getValue());
        }
        return sb.toString();
    }
}
