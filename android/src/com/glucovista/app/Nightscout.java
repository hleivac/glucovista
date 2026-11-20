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
        String u = normalizeUrl(base);
        if (u == null) throw new GlucoException("La dirección de Nightscout no es válida.");
        if (token != null && token.length() > 0 && RedSegura.httpPublico(u)) throw new GlucoException(MSG_HTTP_TOKEN);
        String q = u + "/api/v1/entries/sgv.json?count=" + count;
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
