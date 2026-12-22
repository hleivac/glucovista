package com.glucovista.app;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Cliente de Nightscout: GET /api/v1/entries/sgv.json */
public final class Nightscout {
    public static final int COUNT = 160; // ~13 h con lecturas cada 5 min
    private final Transport http;

    public Nightscout(Transport http) { this.http = http; }

    /** Acepta con o sin https:// y con o sin "/" final. null si no es una URL usable. */
    public static String normalizeUrl(String raw) {
        if (raw == null) return null;
        String u = raw.trim();
        if (u.length() == 0) return null;
        if (!u.matches("(?i)^https?://.*")) u = "https://" + u;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (!u.matches("(?i)^https?://[A-Za-z0-9.\\-\\[\\]:]+(/[^\\s?#]*)?$")) return null;
        return u;
    }

    public static final String MSG_HTTP_TOKEN = "Por seguridad, el token solo se envía por https:// (o por http:// dentro de tu red local: 192.168.x.x, 10.x.x.x o nombres .local).";

    /** "esquema://host[:puerto]/ruta" en minúsculas el esquema y el host, para comparar destinos. */
    public static String destino(String normalizada) {
        int i = normalizada.indexOf("://");
        int j = normalizada.indexOf('/', i + 3);
        if (j < 0) j = normalizada.length();
        return normalizada.substring(0, j).toLowerCase(java.util.Locale.ROOT) + normalizada.substring(j);
    }

    public static String buildUrl(String base, String token, int count) throws GlucoException {
        return buildUrl(base, token, "/api/v1/entries/sgv.json", count);
    }

    /** URL de una colección de la API v1 (ruta fija del código, nunca del usuario) con count y token. */
    static String buildUrl(String base, String token, String ruta, int count) throws GlucoException {
        String u = normalizeUrl(base);
        if (u == null) throw new GlucoException("La dirección de Nightscout no es válida.");
        if (token != null && token.length() > 0 && RedSegura.httpPublico(u)) throw new GlucoException(MSG_HTTP_TOKEN);
        String q = u + ruta + "?count=" + count;
        if (token != null && token.length() > 0) {
            try { q += "&token=" + URLEncoder.encode(token, "UTF-8"); } catch (Exception e) { throw new GlucoException("Token inválido"); }
        }
        return q;
    }

    public Reading fetch(Settings cfg, long now) throws GlucoException, IOException {
        String url = buildUrl(cfg.nsUrl, cfg.nsToken, COUNT);
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("Accept", "application/json");
        h.put("Cache-Control", "no-cache");
        Transport.Response r = http.send("GET", url, h, null);
        if (r.code == 401 || r.code == 403) throw new GlucoException("Nightscout rechazó el acceso: revisa el token.");
        if (r.code == 404) throw new GlucoException("No encontré la API de Nightscout en esa dirección.");
        if (r.code >= 500) throw new GlucoException("Nightscout no responde (HTTP " + r.code + "). Se reintentará.");
        if (r.code >= 400) throw new GlucoException("Nightscout respondió con error (HTTP " + r.code + ").");
        return parse(r.body, now);
    }

    static Reading parse(String body, long now) throws GlucoException {
        List<Object> list = Json.arr(Json.tryParse(body));
        if (list == null) throw new GlucoException("La dirección no parece ser un Nightscout (respuesta no válida).");
        if (list.isEmpty()) throw new GlucoException("Nightscout no tiene lecturas.");
        Reading r = new Reading();
        r.source = "ns";
        r.fetchedAt = now;
        Map<String, Object> newest = null;      // la más nueva con hora confiable
        Long newestT = null;
        Map<String, Object> primera = null;     // respaldo: primera válida aunque no tenga hora usable
        long limite = now + Reading.FUTURO_MAX_S;
        for (Object o : list) {
            Map<String, Object> e = Json.obj(o);
            if (e == null) continue;
            Double sgv = Json.num(e, "sgv");
            if (!Reading.mgdlValido(sgv)) continue;              // en positivo: NaN no pasa
            if (primera == null) primera = e;
            Long t = timeOf(e);
            if (t == null || t > limite) continue;               // sin fecha o del futuro: no tapa a las reales
            r.history.add(new long[]{t, Math.round(sgv)});
            if (newestT == null || t > newestT) { newest = e; newestT = t; }
        }
        if (primera == null) throw new GlucoException("Nightscout no tiene lecturas de glucosa válidas.");
        if (newest == null) { newest = primera; newestT = null; }   // se muestra, pero nunca como vigente
        r.mgdl = (int) Math.round(Json.num(newest, "sgv"));
        r.trend = Trend.fromNightscout(Json.str(newest, "direction"));
        r.time = newestT;
        r.normalizeHistory();
        r.ok = true;
        return r;
    }

    // ------------------------------------------------------------------
    // Estado de la bomba y del lazo (devicestatus). Opcional: si falla, la glucosa se muestra igual.
    // ------------------------------------------------------------------
    /** Registros de devicestatus pedidos: el lazo y la bomba suelen subir registros separados. */
    public static final int DS_COUNT = 6;
    /** Solo se muestra un estado de hace menos de 30 min. */
    public static final long DS_MAX_S = 30 * 60;

    /** Completa iob, cob, reservorio y batería de r con lo más reciente de devicestatus. Nunca lanza por datos. */
    public void fetchDeviceStatus(Settings cfg, Reading r, long now) throws GlucoException, IOException {
        String url = buildUrl(cfg.nsUrl, cfg.nsToken, "/api/v1/devicestatus.json", DS_COUNT);
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("Accept", "application/json");
        h.put("Cache-Control", "no-cache");
        Transport.Response resp = http.send("GET", url, h, null);
        if (resp.code != 200) return;                 // sin permiso o sin la colección: no hay datos de bomba
        parseDeviceStatus(resp.body, r, now);
    }

    /**
     * Formatos conocidos (el primero que traiga cada dato, del registro más nuevo al más viejo):
     * Loop (loop.iob.iob, loop.cob.cob), AAPS/OpenAPS (openaps.iob.iob o openaps.iob[0].iob,
     * openaps.suggested.COB o openaps.enacted.COB), Medtronic por CareLink/600-series
     * (pump.iob.bolusiob) y, para todos, pump.reservoir y pump.battery.percent.
     */
    public static void parseDeviceStatus(String body, Reading r, long now) {
        List<Object> list = Json.arr(Json.tryParse(body));
        if (list == null) return;
        for (Object o : list) {
            Map<String, Object> e = Json.obj(o);
            if (e == null) continue;
            Long t = isoUtc(Json.str(e, "created_at"));
            if (t == null) t = timeOf(e);
            if (t == null || t > now + Reading.FUTURO_MAX_S || now - t > DS_MAX_S) continue;
            Map<String, Object> loop = Json.obj(e, "loop"), aps = Json.obj(e, "openaps"), pump = Json.obj(e, "pump");
            boolean algo = false;
            if (r.iob == null) {
                Double v = Json.num(Json.obj(loop, "iob"), "iob");
                if (v == null) v = Json.num(Json.obj(aps, "iob"), "iob");
                if (v == null) { List<Object> a = Json.arr(aps, "iob"); if (a != null && !a.isEmpty()) v = Json.num(Json.obj(a.get(0)), "iob"); }
                if (v == null) v = Json.num(Json.obj(pump, "iob"), "bolusiob");
                if (v == null) v = Json.num(Json.obj(pump, "iob"), "iob");
                r.iob = enRango(v, -10, 60); algo |= r.iob != null;
            }
            if (r.cob == null) {
                Double v = Json.num(Json.obj(loop, "cob"), "cob");
                if (v == null) v = Json.num(Json.obj(aps, "suggested"), "COB");
                if (v == null) v = Json.num(Json.obj(aps, "enacted"), "COB");
                r.cob = enRango(v, 0, 600); algo |= r.cob != null;
            }
            if (r.reservoir == null) { r.reservoir = enRango(Json.num(pump, "reservoir"), 0, 1000); algo |= r.reservoir != null; }
            if (r.pumpBattery == null) {
                Double b = enRango(Json.num(Json.obj(pump, "battery"), "percent"), 0, 100);
                if (b != null) { r.pumpBattery = (int) Math.round(b); algo = true; }
            }
            if (algo && (r.pumpAt == null || t > r.pumpAt)) r.pumpAt = t;
        }
    }

    private static Double enRango(Double v, double min, double max) {
        return (v != null && v >= min && v <= max) ? v : null;   // en positivo: NaN no pasa
    }

    private static final java.util.regex.Pattern ISO = java.util.regex.Pattern.compile(
            "^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.\\d+)?(Z|[+-]\\d{2}:?\\d{2})?$");

    /** ISO 8601 ("2025-01-02T03:04:05.000Z" o con desfase) a epoch s; sin zona se toma como UTC. null si no se puede leer. */
    public static Long isoUtc(String s) {
        if (s == null) return null;
        java.util.regex.Matcher m = ISO.matcher(s.trim());
        if (!m.matches()) return null;
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        c.clear();
        c.setLenient(false);
        try {
            c.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
            long t = c.getTimeInMillis() / 1000;
            String z = m.group(7);
            if (z != null && !"Z".equals(z)) {
                String d = z.replace(":", "");
                int off = Integer.parseInt(d.substring(1, 3)) * 3600 + Integer.parseInt(d.substring(3, 5)) * 60;
                t -= "+".equals(d.substring(0, 1)) ? off : -off;
            }
            return t;
        } catch (RuntimeException e) {
            return null;                               // fecha imposible (mes 13, etc.)
        }
    }

    /** "date" en milisegundos (o "mills"). null si no se puede leer. */
    static Long timeOf(Map<String, Object> e) {
        Double d = Json.num(e, "date");
        if (d == null) d = Json.num(e, "mills");
        if (d == null || d <= 0) return null;
        double v = d;
        if (v < 100000000000.0) return null;   // no parece epoch en ms
        return (long) (v / 1000.0);
    }
}
