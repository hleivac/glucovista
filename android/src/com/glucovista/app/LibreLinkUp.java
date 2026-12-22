package com.glucovista.app;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * Cliente de LibreLinkUp (API pública de la app de seguidores).
 * Guarda la sesión (token, vencimiento, Account-Id, servidor, versión) en un KeyValue
 * y la reutiliza hasta que vence o el servidor la rechaza (401/403).
 */
public final class LibreLinkUp {
    public static final String DEFAULT_VERSION = "4.16.0";
    public static final String GLOBAL = "https://api.libreview.io";
    static final String UA = "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    static final int MAX_LOGIN_STEPS = 4;
    static final long TOKEN_MARGIN_S = 300;
    static final long PATIENT_REFRESH_S = 3600;

    public static final String MSG_TERMS = "LibreLinkUp pide aceptar términos nuevos: abre la app oficial LibreLinkUp con la cuenta seguidora, acéptalos y vuelve a intentar.";
    public static final String MSG_LOGIN = "LibreLinkUp no aceptó el ingreso: revisa el correo y la contraseña de la cuenta seguidora.";
    public static final String MSG_NO_PATIENT = "Esta cuenta no sigue a ningún paciente.";
    public static final String MSG_LOOP = "LibreLinkUp redirigió demasiadas veces; intenta elegir la región manualmente.";
    public static final String MSG_RATE = "LibreLinkUp está limitando las consultas; espera unos minutos.";

    private final Transport http;
    private final KeyValue store;

    /** Señal interna: el token ya no sirve. */
    static final class AuthExpired extends Exception {}

    public LibreLinkUp(Transport http, KeyValue sessionStore) {
        this.http = http;
        this.store = sessionStore;
    }

    public static String serverFor(String region) {
        if (region == null || region.length() == 0 || "auto".equals(region) || "global".equals(region)) return GLOBAL;
        return "https://api-" + region + ".libreview.io";
    }

    public Reading fetch(Settings cfg, final long now, final TimeZone localTz) throws GlucoException, IOException {
        return conSesion(cfg, now, new Paso<Reading>() {
            @Override public Reading run() throws GlucoException, IOException, AuthExpired { return readPatient(now, localTz); }
        });
    }

    /** Una persona que sigue la cuenta: id de LibreLinkUp y su lectura (ok=false si no tiene lecturas). */
    public static final class Persona {
        public final String id;
        public final Reading r;
        Persona(String id, Reading r) { this.id = id; this.r = r; }
    }

    /** Todas las personas que sigue la cuenta, con su última lectura (una sola consulta). */
    public List<Persona> family(Settings cfg, final long now, final TimeZone localTz) throws GlucoException, IOException {
        return conSesion(cfg, now, new Paso<List<Persona>>() {
            @Override public List<Persona> run() throws GlucoException, IOException, AuthExpired { return readFamily(now, localTz); }
        });
    }

    /** La persona que se muestra en la pantalla principal (queda guardada en la sesión de esta cuenta). */
    public static void elegir(KeyValue store, String pid, long now) throws GlucoException {
        if (pid == null || !pid.matches("^[A-Za-z0-9-]{1,80}$")) throw new GlucoException("Identificador de paciente inválido.");
        store.put("llu.elegido", pid);
        store.put("llu.patient", pid);
        store.put("llu.patientAt", String.valueOf(now));
        store.put("llu.patientName", "");
    }

    interface Paso<T> { T run() throws GlucoException, IOException, AuthExpired; }

    /** Ingresa si hace falta y, si el servidor rechaza el token, vuelve a ingresar una sola vez. */
    private <T> T conSesion(Settings cfg, long now, Paso<T> paso) throws GlucoException, IOException {
        if (cfg.lluEmail.length() == 0 || cfg.lluPassword.length() == 0) throw new GlucoException("Falta el correo o la contraseña de LibreLinkUp");
        String owner = owner(cfg);
        boolean fromStore = sessionValid(owner, now);
        if (!fromStore) login(cfg, owner, now);
        try {
            return paso.run();
        } catch (AuthExpired e) {
            clearToken();
            login(cfg, owner, now);
            try {
                return paso.run();
            } catch (AuthExpired e2) {
                clearToken();
                throw new GlucoException("LibreLinkUp rechazó la sesión; revisa la cuenta.");
            }
        }
    }

    List<Persona> readFamily(long now, TimeZone tz) throws GlucoException, IOException, AuthExpired {
        List<Object> list = Json.arr(getJson("/llu/connections"), "data");
        if (list == null || list.isEmpty()) throw new GlucoException(MSG_NO_PATIENT);
        List<Persona> out = new java.util.ArrayList<Persona>();
        for (Object o : list) {
            Map<String, Object> c = Json.obj(o);
            String pid = Json.str(c, "patientId");
            if (c == null || pid == null || !pid.matches("^[A-Za-z0-9-]{1,80}$")) continue;
            Reading r = new Reading();
            r.source = "llu";
            r.patient = fullName(c);
            r.fetchedAt = now;
            Map<String, Object> meas = Json.obj(c, "glucoseMeasurement");
            r.mgdl = Reading.mgdlFrom(meas);
            r.trend = Trend.fromLibre(Json.num(meas, "TrendArrow"));
            r.time = timeOf(meas, tz, now);
            r.sensorStart = sensorStartOf(null, c, now);
            r.ok = r.mgdl != null;
            if (!r.ok) r.error = "Sin lecturas todavía.";
            out.add(new Persona(pid, r));
            if (out.size() >= 20) break;
        }
        if (out.isEmpty()) throw new GlucoException(MSG_NO_PATIENT);
        return out;
    }

    // ------------------------------------------------------------------
    // Sesión
    // ------------------------------------------------------------------
    /**
     * Huella de la cuenta dueña de la sesión guardada: HMAC-SHA256 con una sal aleatoria
     * propia del equipo (no un hash simple, que permitiría probar contraseñas sin conexión).
     */
    public String owner(Settings cfg) {
        String sal = store.get("llu.sal", "");
        if (sal.length() < 32) {
            sal = Hash.randomHex(16);
            store.put("llu.sal", sal);
        }
        return Hash.hmacSha256Hex(sal, cfg.lluEmail.toLowerCase() + "\n" + cfg.lluPassword + "\n" + cfg.lluRegion);
    }

    boolean sessionValid(String owner, long now) {
        if (!owner.equals(store.get("llu.owner", ""))) return false;
        String tok = store.get("llu.token", "");
        long exp = parseLong(store.get("llu.expires", "0"));
        return tok.length() > 0 && exp - TOKEN_MARGIN_S > now && store.get("llu.account", "").length() > 0;
    }

    void clearToken() {
        store.remove("llu.token");
        store.remove("llu.expires");
    }

    String version() { return store.get("llu.version", DEFAULT_VERSION); }

    Map<String, String> headers(boolean auth) {
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("product", "llu.android");
        h.put("version", version());
        h.put("Accept", "application/json");
        h.put("Content-Type", "application/json");
        h.put("Cache-Control", "no-cache");
        h.put("User-Agent", UA);
        if (auth) {
            h.put("Authorization", "Bearer " + store.get("llu.token", ""));
            h.put("Account-Id", store.get("llu.account", ""));
        }
        return h;
    }

    void login(Settings cfg, String owner, long now) throws GlucoException, IOException {
        String server = serverFor(cfg.lluRegion);
        Map<String, Object> body = Json.map();
        body.put("email", cfg.lluEmail);
        body.put("password", cfg.lluPassword);
        String payload = Json.write(body);
        for (int step = 0; step <= MAX_LOGIN_STEPS; step++) {
            Transport.Response r = http.send("POST", server + "/llu/auth/login", headers(false), payload);
            if (r.code == 429) throw new GlucoException(MSG_RATE);
            Map<String, Object> json = Json.obj(Json.tryParse(r.body));
            if (json == null) {
                if (r.code >= 500) throw new GlucoException("LibreLinkUp no responde (HTTP " + r.code + "). Se reintentará.");
                throw new GlucoException("Respuesta inesperada de LibreLinkUp (HTTP " + r.code + ").");
            }
            Double status = Json.num(json, "status");
            Map<String, Object> data = Json.obj(json, "data");

            String minVer = Json.str(data, "minimumVersion");
            if (minVer != null && minVer.trim().length() > 0 && !minVer.trim().equals(version())) {
                if (!minVer.trim().matches("^[0-9][0-9.]{0,15}$")) throw new GlucoException("LibreLinkUp pidió una versión inválida.");
                store.put("llu.version", minVer.trim());
                continue;
            }
            if (Json.bool(data, "redirect")) {
                String reg = Json.str(data, "region");
                reg = reg == null ? "" : reg.trim().toLowerCase();
                if (!reg.matches("^[a-z0-9]{2,5}$")) throw new GlucoException("LibreLinkUp indicó una región inválida.");
                server = serverFor(reg);
                continue;
            }
            if (status != null && status.intValue() == 4) throw new GlucoException(MSG_TERMS);
            Map<String, Object> ticket = Json.obj(data, "authTicket");
            String token = Json.str(ticket, "token");
            if (token == null || token.length() == 0) {
                if (r.code >= 500) throw new GlucoException("LibreLinkUp no responde (HTTP " + r.code + "). Se reintentará.");
                throw new GlucoException(MSG_LOGIN);
            }
            String userId = Json.str(Json.obj(data, "user"), "id");
            if (userId == null || userId.length() == 0) throw new GlucoException("LibreLinkUp devolvió un ingreso incompleto.");
            Double expD = Json.num(ticket, "expires");
            long exp = expD == null ? 0 : expD.longValue();
            if (exp > 100000000000L) exp /= 1000;          // por si llegara en milisegundos
            if (exp <= now) exp = now + 1800;               // sin vencimiento usable: 30 min
            store.put("llu.token", token);
            store.put("llu.expires", String.valueOf(exp));
            store.put("llu.account", Hash.sha256Hex(userId));
            store.put("llu.server", server);
            store.put("llu.owner", owner);
            store.remove("llu.patient");
            store.remove("llu.patientAt");
            return;
        }
        throw new GlucoException(MSG_LOOP);
    }

    // ------------------------------------------------------------------
    // Datos
    // ------------------------------------------------------------------
    private Map<String, Object> getJson(String path) throws GlucoException, IOException, AuthExpired {
        String server = store.get("llu.server", GLOBAL);
        Transport.Response r = http.send("GET", server + path, headers(true), null);
        if (r.code == 401 || r.code == 403) throw new AuthExpired();
        if (r.code == 429) throw new GlucoException(MSG_RATE);
        Map<String, Object> json = Json.obj(Json.tryParse(r.body));
        if (json == null) {
            if (r.code >= 500) throw new GlucoException("LibreLinkUp no responde (HTTP " + r.code + "). Se reintentará.");
            throw new GlucoException("Respuesta inesperada de LibreLinkUp (HTTP " + r.code + ").");
        }
        Double st = Json.num(json, "status");
        if (st != null && st.intValue() == 4) throw new GlucoException(MSG_TERMS);
        if (st != null && st.intValue() != 0) {
            // Algunos rechazos de sesión llegan como status distinto de 0 con HTTP 200.
            Map<String, Object> err = Json.obj(json, "error");
            String m = Json.str(err, "message");
            if (m != null && m.toLowerCase().contains("token")) throw new AuthExpired();
            throw new GlucoException("LibreLinkUp devolvió un error (código " + st.intValue() + ").");
        }
        return json;
    }

    Reading readPatient(long now, TimeZone tz) throws GlucoException, IOException, AuthExpired {
        String pid = store.get("llu.patient", "");
        long pidAt = parseLong(store.get("llu.patientAt", "0"));
        Map<String, Object> fallbackMeas = null;
        String name = store.get("llu.patientName", "");
        if (pid.length() == 0 || now - pidAt > PATIENT_REFRESH_S) {
            Map<String, Object> conns = getJson("/llu/connections");
            List<Object> list = Json.arr(conns, "data");
            if (list == null || list.isEmpty()) throw new GlucoException(MSG_NO_PATIENT);
            Map<String, Object> chosen = null;
            String elegido = store.get("llu.elegido", "");
            for (Object o : list) {                    // la persona elegida en Familia, si la cuenta todavía la sigue
                Map<String, Object> c = Json.obj(o);
                if (c != null && elegido.length() > 0 && elegido.equals(Json.str(c, "patientId"))) { chosen = c; break; }
            }
            for (Object o : list) {
                if (chosen != null) break;
                Map<String, Object> c = Json.obj(o);
                if (c != null && Json.obj(c, "glucoseMeasurement") != null) { chosen = c; break; }
            }
            if (chosen == null) chosen = Json.obj(list.get(0));
            pid = Json.str(chosen, "patientId");
            if (pid == null || pid.length() == 0) throw new GlucoException(MSG_NO_PATIENT);
            if (!pid.matches("^[A-Za-z0-9-]{1,80}$")) throw new GlucoException("Identificador de paciente inválido.");
            name = fullName(chosen);
            fallbackMeas = Json.obj(chosen, "glucoseMeasurement");
            store.put("llu.patient", pid);
            store.put("llu.patientAt", String.valueOf(now));
            store.put("llu.patientName", name);
        }

        Map<String, Object> graph = getJson("/llu/connections/" + pid + "/graph");
        Map<String, Object> data = Json.obj(graph, "data");
        Map<String, Object> conn = Json.obj(data, "connection");
        Map<String, Object> meas = Json.obj(conn, "glucoseMeasurement");
        if (meas == null) meas = fallbackMeas;
        String n2 = fullName(conn);
        if (n2.length() > 0) name = n2;

        Reading r = new Reading();
        r.source = "llu";
        r.patient = name;
        r.fetchedAt = now;
        List<Object> gd = Json.arr(data, "graphData");
        if (gd != null) {
            for (Object o : gd) {
                Map<String, Object> g = Json.obj(o);
                Integer v = Reading.mgdlFrom(g);
                Long t = timeOf(g, tz, now);
                if (v != null && t != null) r.history.add(new long[]{t, v});
            }
        }
        if (meas == null) throw new GlucoException("LibreLinkUp no tiene lecturas del paciente todavía.");
        r.mgdl = Reading.mgdlFrom(meas);
        if (r.mgdl == null) throw new GlucoException("La lectura de LibreLinkUp no trae un valor válido.");
        r.trend = Trend.fromLibre(Json.num(meas, "TrendArrow"));
        r.sensorStart = sensorStartOf(data, conn, now);
        r.time = timeOf(meas, tz, now);
        if (r.time != null) r.history.add(new long[]{r.time, r.mgdl});
        r.normalizeHistory();
        r.ok = true;
        return r;
    }

    /** Diferencia máxima aceptada entre la hora local del paciente y UTC (UTC-12 a UTC+14). */
    static final long DESFASE_MIN_S = -12 * 3600L, DESFASE_MAX_S = 14 * 3600L;

    /**
     * Hora de una medición (epoch s) o null si no es confiable:
     * - FactoryTimestamp (UTC) manda. Si viene pero no se puede leer, no se usa el respaldo.
     * - Si también viene Timestamp (hora local del paciente), la diferencia entre ambos debe ser
     *   un desfase horario posible (entre -12 y +14 h, en múltiplos de 15 min con 2 min de margen);
     *   si no, los sellos son incoherentes y la lectura se descarta.
     * - Timestamp solo se usa si falta FactoryTimestamp, interpretado en la zona configurada,
     *   y nunca si queda en el futuro (tolerancia 0): así un error de zona solo puede hacer
     *   que la lectura parezca más vieja, nunca más nueva.
     */
    public static Long timeOf(Map<String, Object> m, TimeZone tz, long now) {
        if (m == null) return null;
        String fac = Json.str(m, "FactoryTimestamp");
        String loc = Json.str(m, "Timestamp");
        boolean hayFac = fac != null && fac.trim().length() > 0;
        if (hayFac) {
            Long t = LluTime.parseUtc(fac);
            if (t == null) return null;
            Long l = LluTime.parseUtc(loc);           // la hora local "como si fuera UTC"
            if (l != null) {
                long d = l - t;
                if (d < DESFASE_MIN_S || d > DESFASE_MAX_S) return null;
                long resto = ((d % 900) + 900) % 900;
                if (resto > 120 && resto < 780) return null;
            }
            return t;
        }
        Long t = LluTime.parse(loc, tz == null ? TimeZone.getDefault() : tz);
        if (t == null || t > now) return null;
        return t;
    }

    /**
     * Inicio del sensor: connection.sensor.a (epoch s). Respaldo: el más nuevo de activeSensors[].sensor.a.
     * null si no viene o no es creíble.
     */
    public static Long sensorStartOf(Map<String, Object> data, Map<String, Object> conn, long now) {
        Long t = Reading.sensorStartValido(Json.num(Json.obj(conn, "sensor"), "a"), now);
        if (t != null) return t;
        List<Object> act = Json.arr(data, "activeSensors");
        if (act == null) return null;
        Long mejor = null;
        for (Object o : act) {
            Long a = Reading.sensorStartValido(Json.num(Json.obj(Json.obj(o), "sensor"), "a"), now);
            if (a != null && (mejor == null || a > mejor)) mejor = a;
        }
        return mejor;
    }

    static String fullName(Map<String, Object> c) {
        if (c == null) return "";
        String f = Json.str(c, "firstName"), l = Json.str(c, "lastName");
        String s = ((f == null ? "" : f) + " " + (l == null ? "" : l)).trim();
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (Exception e) { return 0; }
    }
}
