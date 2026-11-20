import com.glucovista.app.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * Pruebas del cliente de datos en el host (sin Android). Ejecutar con tests/run.sh.
 * Usa respuestas JSON de ejemplo de tests/fixtures y un transporte simulado.
 */
public class CoreTest {
    static final long NOW = 1795129620L;        // 2026-11-19 23:07:00 UTC
    static String FIX = "tests/fixtures/";
    static int passed = 0, failed = 0;

    // ------------------------------------------------------------------
    static final class Call {
        final String method, url; final Map<String, String> headers; final String body;
        Call(String m, String u, Map<String, String> h, String b) { method = m; url = u; headers = h; body = b; }
    }

    static final class FakeHttp implements Transport {
        final List<String[]> script = new ArrayList<String[]>();   // {urlFragment, code, body | "!io"}
        final List<Call> calls = new ArrayList<Call>();
        FakeHttp on(String frag, int code, String body) { script.add(new String[]{frag, String.valueOf(code), body}); return this; }
        @Override public synchronized Response send(String method, String url, Map<String, String> headers, String body) throws IOException {
            calls.add(new Call(method, url, new LinkedHashMap<String, String>(headers), body));
            if (script.isEmpty()) throw new AssertionError("Petición inesperada: " + method + " " + url);
            String[] s = script.remove(0);
            if (!url.contains(s[0])) throw new AssertionError("Se esperaba " + s[0] + " y llegó " + url);
            if ("!io".equals(s[2])) throw new IOException("red caída");
            try { Thread.sleep(5); } catch (InterruptedException ignored) {}
            return new Response(Integer.parseInt(s[1]), s[2]);
        }
    }

    static final class FakeClock implements DataClient.Clock {
        long t = NOW;
        @Override public long now() { return t; }
    }

    static String fx(String name) throws IOException {
        return new String(Files.readAllBytes(Paths.get(FIX + name)), StandardCharsets.UTF_8);
    }

    static void check(boolean cond, String what) {
        if (cond) { passed++; } else { failed++; System.out.println("  FALLA: " + what); }
    }

    static void eq(Object exp, Object got, String what) {
        boolean ok = exp == null ? got == null : exp.equals(got);
        check(ok, what + " (esperado " + exp + ", obtenido " + got + ")");
    }

    static Settings llu() {
        Settings s = new Settings();
        s.source = "llu"; s.lluEmail = "seguidor@ejemplo.cl"; s.lluPassword = "secreta"; s.lluRegion = "auto";
        return s;
    }

    // ------------------------------------------------------------------
    public static void main(String[] a) throws Exception {
        if (a.length > 0) FIX = a[0];
        TimeZone.setDefault(TimeZone.getTimeZone("America/Santiago"));
        String[] names = {"json", "trends", "times", "values", "lluRedirect", "lluMinVersion", "lluStatus4", "lluBadLogin",
                "lluNoPatients", "lluSessionReuse", "lluReauth", "lluLoop", "lluBadTime", "nightscout", "nsNoDate",
                "staleRules", "cache", "concurrent", "transientError", "settingsMask", "ranges", "demo", "contract",
                "miniPolicy", "startPolicy", "tonal", "apariencia", "settingsNew"};
        for (String n : names) {
            int before = failed;
            try {
                CoreTest.class.getDeclaredMethod(n).invoke(null);
            } catch (java.lang.reflect.InvocationTargetException e) {
                failed++;
                System.out.println("  EXCEPCIÓN en " + n + ": " + e.getCause());
                e.getCause().printStackTrace(System.out);
            }
            System.out.println((failed == before ? "ok    " : "FALLÓ ") + n);
        }
        System.out.println("\n" + passed + " comprobaciones correctas, " + failed + " fallidas");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------
    static void json() {
        Object o = Json.parse("{\"a\":[1,2.5,\"x\\u00e9\\n\"],\"b\":null,\"c\":true,\"d\":-3}");
        Map<String, Object> m = Json.obj(o);
        eq(3, Json.arr(m, "a").size(), "lista");
        eq("xé\n", Json.arr(m, "a").get(2), "texto con escapes");
        check(m.containsKey("b") && m.get("b") == null, "null");
        eq(-3.0, Json.num(m, "d"), "negativo");
        eq("{\"s\":\"\\u003cb\\u003e\\\"\"}", Json.write(Json.obj(Json.parse("{\"s\":\"<b>\\\"\"}"))), "escape seguro");
        check(Json.tryParse("<html>") == null, "no JSON -> null");
    }

    static void trends() {
        eq(-2, Trend.fromLibre(1.0), "LLU 1");
        eq(-1, Trend.fromLibre(2.0), "LLU 2");
        eq(0, Trend.fromLibre(3.0), "LLU 3");
        eq(1, Trend.fromLibre(4.0), "LLU 4");
        eq(2, Trend.fromLibre(5.0), "LLU 5");
        eq(null, Trend.fromLibre(0.0), "LLU 0 desconocida");
        eq(null, Trend.fromLibre(6.0), "LLU 6 desconocida");
        eq(null, Trend.fromLibre(null), "LLU ausente");
        eq(3, Trend.fromNightscout("DoubleUp"), "NS DoubleUp");
        eq(-3, Trend.fromNightscout("DoubleDown"), "NS DoubleDown");
        eq(1, Trend.fromNightscout("FortyFiveUp"), "NS 45 up");
        eq(null, Trend.fromNightscout("NOT COMPUTABLE"), "NS desconocida");
        eq("↗", Trend.arrow(1), "flecha subiendo lento");
        eq("", Trend.arrow(null), "sin flecha");
        eq("⇈", Trend.arrow(3), "doble flecha");
    }

    static void times() {
        eq(1795129500L, LluTime.parseUtc("11/19/2026 11:05:00 PM"), "PM UTC");
        eq(1795046400L, LluTime.parseUtc("11/19/2026 12:00:00 AM"), "medianoche");
        eq(1795089600L, LluTime.parseUtc("11/19/2026 12:00:00 PM"), "mediodía");
        eq(1795129500L, LluTime.parseUtc("11/19/2026 23:05:00"), "24 h sin AM/PM");
        eq(null, LluTime.parseUtc("2/30/2026 1:00:00 PM"), "30 de febrero");
        eq(null, LluTime.parseUtc("13/01/2026 1:00:00 PM"), "mes 13");
        eq(null, LluTime.parseUtc(""), "vacío");
        eq(null, LluTime.parseUtc(null), "nulo");
        eq(null, LluTime.parseUtc("ayer"), "basura");
        // Timestamp local de Chile (UTC-3 en noviembre)
        eq(1795129500L, LluTime.parse("11/19/2026 8:05:00 PM", TimeZone.getTimeZone("America/Santiago")), "hora local Chile");
        eq("11/19/2026 11:05:00 PM", LluTime.formatUtc(1795129500L), "formato");
    }

    static void values() {
        Map<String, Object> m = Json.obj(Json.parse("{\"Value\":6.1}"));
        eq(110, Reading.mgdlFrom(m), "mmol/L -> mg/dL");
        m = Json.obj(Json.parse("{\"Value\":150,\"ValueInMgPerDl\":151}"));
        eq(151, Reading.mgdlFrom(m), "ValueInMgPerDl preferido");
        m = Json.obj(Json.parse("{\"Value\":98}"));
        eq(98, Reading.mgdlFrom(m), "Value en mg/dL");
        m = Json.obj(Json.parse("{}"));
        eq(null, Reading.mgdlFrom(m), "sin valor");
    }

    static void lluRedirect() throws Exception {
        FakeHttp h = new FakeHttp()
                .on("https://api.libreview.io/llu/auth/login", 200, fx("llu_login_redirect.json"))
                .on("https://api-eu.libreview.io/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("https://api-eu.libreview.io/llu/connections", 200, fx("llu_connections.json"))
                .on("https://api-eu.libreview.io/llu/connections/bbbb2222-0000-4000-8000-000000000002/graph", 200, fx("llu_graph.json"));
        KeyValue kv = new KeyValue.Memory();
        DataClient dc = new DataClient(h, kv, new FakeClock());
        Reading r = dc.read(llu(), false);
        check(r.ok, "lectura ok: " + r.error);
        eq(142, r.mgdl, "valor actual del gráfico");
        eq(1, r.trend, "TrendArrow 4 -> +1");
        eq(1795129500L, r.time, "FactoryTimestamp UTC");
        eq(2, r.ageMinutes(NOW), "antigüedad 2 min");
        eq("Ana Rojas", r.patient, "primer paciente CON medición");
        eq(4, r.history.size(), "historial (descarta fecha ilegible)");
        eq(110L, r.history.get(2)[1], "historial con Value mmol/L");
        check(r.history.get(0)[0] < r.history.get(1)[0], "historial ordenado");
        Call login = h.calls.get(0);
        eq("POST", login.method, "login POST");
        eq("llu.android", login.headers.get("product"), "cabecera product");
        eq("4.16.0", login.headers.get("version"), "versión inicial");
        eq("application/json", login.headers.get("Accept"), "Accept");
        eq("no-cache", login.headers.get("Cache-Control"), "Cache-Control");
        check(login.headers.get("User-Agent").contains("Android"), "User-Agent Android");
        check(login.body.contains("\"email\":\"seguidor@ejemplo.cl\"") && login.body.contains("\"password\":\"secreta\""), "cuerpo login");
        Call conn = h.calls.get(2);
        eq("Bearer eyJhbGciOiJIUzI1NiJ9.ejemplo.firma", conn.headers.get("Authorization"), "Bearer");
        eq(Hash.sha256Hex("7f3c1a52-90de-4b7a-a1c4-5e2b8d6f0a11"), conn.headers.get("Account-Id"), "Account-Id = SHA-256(user.id)");
        check(conn.headers.get("Account-Id").matches("^[0-9a-f]{64}$"), "Account-Id hex minúscula");
        eq("https://api-eu.libreview.io", kv.get("llu.server", ""), "servidor regional guardado");
    }

    static void lluMinVersion() throws Exception {
        FakeHttp h = new FakeHttp()
                .on("/llu/auth/login", 200, fx("llu_login_minver.json"))
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections.json"))
                .on("/graph", 200, fx("llu_graph.json"));
        KeyValue kv = new KeyValue.Memory();
        Reading r = new DataClient(h, kv, new FakeClock()).read(llu(), false);
        check(r.ok, "ok tras versión mínima: " + r.error);
        eq("4.16.0", h.calls.get(0).headers.get("version"), "1er intento 4.16.0");
        eq("4.17.0", h.calls.get(1).headers.get("version"), "2º intento con minimumVersion");
        eq("4.17.0", h.calls.get(3).headers.get("version"), "versión recordada en consultas");
        eq("4.17.0", kv.get("llu.version", ""), "versión guardada");
    }

    static void lluStatus4() throws Exception {
        FakeHttp h = new FakeHttp().on("/llu/auth/login", 200, fx("llu_login_status4.json"));
        Reading r = new DataClient(h, new KeyValue.Memory(), new FakeClock()).read(llu(), false);
        check(!r.ok, "status 4 falla");
        eq(LibreLinkUp.MSG_TERMS, r.error, "mensaje de términos");
        check(r.mgdl == null, "sin valor inventado");
    }

    static void lluBadLogin() throws Exception {
        FakeHttp h = new FakeHttp().on("/llu/auth/login", 200, fx("llu_login_bad.json"));
        Reading r = new DataClient(h, new KeyValue.Memory(), new FakeClock()).read(llu(), false);
        eq(LibreLinkUp.MSG_LOGIN, r.error, "credenciales incorrectas");
        FakeHttp h2 = new FakeHttp().on("/llu/auth/login", 502, "<html>Bad gateway</html>");
        Reading r2 = new DataClient(h2, new KeyValue.Memory(), new FakeClock()).read(llu(), false);
        check(r2.error != null && r2.error.contains("502"), "HTTP 502 no JSON: " + r2.error);
    }

    static void lluNoPatients() throws Exception {
        FakeHttp h = new FakeHttp()
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections_empty.json"));
        Reading r = new DataClient(h, new KeyValue.Memory(), new FakeClock()).read(llu(), false);
        eq(LibreLinkUp.MSG_NO_PATIENT, r.error, "sin pacientes");
    }

    static void lluSessionReuse() throws Exception {
        FakeHttp h = new FakeHttp()
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections.json"))
                .on("/graph", 200, fx("llu_graph.json"))
                .on("/graph", 200, fx("llu_graph.json"));
        KeyValue kv = new KeyValue.Memory();
        FakeClock clk = new FakeClock();
        DataClient dc = new DataClient(h, kv, clk);
        dc.read(llu(), false);
        clk.t += 60;
        Reading r = dc.read(llu(), false);
        check(r.ok && !r.cached, "segunda consulta real");
        eq(4, h.calls.size(), "sin nuevo login ni connections (sesión y paciente reutilizados)");
        // Una sesión nueva (otro proceso) con el mismo almacén también la reutiliza
        FakeHttp h2 = new FakeHttp().on("/graph", 200, fx("llu_graph.json"));
        clk.t += 60;
        Reading r2 = new DataClient(h2, kv, clk).read(llu(), false);
        check(r2.ok, "sesión persistida reutilizada");
        // Si cambia la contraseña, la sesión anterior no se usa
        Settings s = llu(); s.lluPassword = "otra";
        FakeHttp h3 = new FakeHttp().on("/llu/auth/login", 200, fx("llu_login_bad.json"));
        Reading r3 = new DataClient(h3, kv, clk).read(s, false);
        eq(LibreLinkUp.MSG_LOGIN, r3.error, "credenciales nuevas obligan a ingresar");
        // Token vencido (con margen) -> ingresa de nuevo
        FakeHttp h4 = new FakeHttp()
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections.json"))
                .on("/graph", 200, fx("llu_graph.json"));
        KeyValue kv4 = new KeyValue.Memory();
        FakeClock c4 = new FakeClock();
        new DataClient(h4, kv4, c4).read(llu(), false);
        c4.t = 1795734420L - 100;   // dentro del margen de vencimiento
        FakeHttp h5 = new FakeHttp()
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections.json"))
                .on("/graph", 200, fx("llu_graph.json"));
        new DataClient(h5, kv4, c4).read(llu(), false);
        eq("POST", h5.calls.get(0).method, "token por vencer -> nuevo ingreso");
    }

    static void lluReauth() throws Exception {
        KeyValue kv = new KeyValue.Memory();
        FakeClock clk = new FakeClock();
        FakeHttp h = new FakeHttp()
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections.json"))
                .on("/graph", 200, fx("llu_graph.json"))
                .on("/graph", 401, "{\"message\":\"unauthorized\"}")
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections.json"))
                .on("/graph", 200, fx("llu_graph.json"));
        DataClient dc = new DataClient(h, kv, clk);
        dc.read(llu(), false);
        clk.t += 60;
        Reading r = dc.read(llu(), false);
        check(r.ok, "401 -> reingreso y éxito: " + r.error);
        eq(7, h.calls.size(), "un solo reingreso");
    }

    static void lluLoop() throws Exception {
        FakeHttp h = new FakeHttp();
        for (int i = 0; i < 5; i++) h.on("/llu/auth/login", 200, fx("llu_login_redirect.json"));
        Reading r = new DataClient(h, new KeyValue.Memory(), new FakeClock()).read(llu(), false);
        eq(LibreLinkUp.MSG_LOOP, r.error, "corta el bucle de redirecciones");
        check(h.calls.size() <= 5, "máximo 5 intentos (" + h.calls.size() + ")");
    }

    static void lluBadTime() throws Exception {
        FakeHttp h = new FakeHttp()
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections.json"))
                .on("/graph", 200, fx("llu_graph_badtime.json"));
        Reading r = new DataClient(h, new KeyValue.Memory(), new FakeClock()).read(llu(), false);
        check(r.ok, "lectura llega");
        eq(null, r.time, "hora ilegible -> null");
        check(!r.isFresh(NOW, 5), "hora ilegible = dato viejo");
        eq(null, r.trend, "TrendArrow 9 -> desconocida");
        Map<String, Object> m = r.toMap(NOW, 5);
        eq(Boolean.TRUE, m.get("stale"), "contrato marca stale");
        eq(null, m.get("ageMin"), "sin antigüedad");
    }

    static void nightscout() throws Exception {
        eq("https://mi.ns.cl", Nightscout.normalizeUrl("mi.ns.cl/"), "sin esquema y con /");
        eq("http://192.168.1.5:1337", Nightscout.normalizeUrl(" http://192.168.1.5:1337// "), "http explícito");
        eq("https://x.cl/ns", Nightscout.normalizeUrl("https://x.cl/ns/"), "subruta");
        eq(null, Nightscout.normalizeUrl("javascript:alert(1)"), "URL inválida");
        eq("https://mi.ns.cl/api/v1/entries/sgv.json?count=5&token=lector-1+a%26b%3D", Nightscout.buildUrl("mi.ns.cl", "lector-1 a&b=", 5), "token codificado");
        Settings s = new Settings();
        s.source = "ns"; s.nsUrl = "mi.ns.cl"; s.nsToken = "t0k";
        FakeHttp h = new FakeHttp().on("https://mi.ns.cl/api/v1/entries/sgv.json?count=", 200, fx("ns_entries.json"));
        Reading r = new DataClient(h, new KeyValue.Memory(), new FakeClock()).read(s, false);
        check(r.ok, "NS ok");
        eq(187, r.mgdl, "sgv más nuevo");
        eq(3, r.trend, "DoubleUp = +3");
        eq(1795129440L, r.time, "date ms -> s");
        eq(3, r.history.size(), "historial NS");
        check(h.calls.get(0).url.endsWith("&token=t0k"), "token en la URL");
        FakeHttp h2 = new FakeHttp().on("sgv.json", 401, "{\"status\":401}");
        Reading r2 = new DataClient(h2, new KeyValue.Memory(), new FakeClock()).read(s, false);
        check(r2.error != null && r2.error.contains("token"), "401 NS");
    }

    static void nsNoDate() throws Exception {
        Settings s = new Settings();
        s.source = "ns"; s.nsUrl = "https://mi.ns.cl";
        FakeHttp h = new FakeHttp().on("sgv.json", 200, fx("ns_nodate.json"));
        Reading r = new DataClient(h, new KeyValue.Memory(), new FakeClock()).read(s, false);
        eq(95, r.mgdl, "valor");
        eq(null, r.time, "sin fecha");
        check(!r.isFresh(NOW, 5), "sin fecha = viejo");
    }

    static void staleRules() {
        Reading r = new Reading();
        r.mgdl = 120; r.ok = true;
        r.time = NOW - 4 * 60;
        check(r.isFresh(NOW, 5), "4 min vigente");
        r.time = NOW - 5 * 60;
        check(r.isFresh(NOW, 5), "5 min justos vigente");
        r.time = NOW - 5 * 60 - 1;
        check(!r.isFresh(NOW, 5), "más de 5 min = viejo");
        eq(5, r.ageMinutes(NOW), "antigüedad 5");
        r.time = NOW - 12 * 60;
        check(r.isFresh(NOW, 15), "umbral configurable 15");
        r.time = NOW + 20 * 60;
        check(!r.isFresh(NOW, 5), "20 min en el futuro = no confiable");
        r.time = NOW + 30;
        check(r.isFresh(NOW, 5), "desfase de reloj pequeño tolerado");
        eq(0, r.ageMinutes(NOW), "futuro cercano = ahora");
        eq("ahora", Ranges.ageText(0), "texto ahora");
        eq("hace 3 min", Ranges.ageText(3), "texto 3 min");
        eq("hace 2 h 5 min", Ranges.ageText(125), "texto horas");
    }

    static void cache() throws Exception {
        Settings s = new Settings();
        s.source = "ns"; s.nsUrl = "mi.ns.cl";
        FakeHttp h = new FakeHttp()
                .on("sgv.json", 200, fx("ns_entries.json"))
                .on("sgv.json", 200, fx("ns_entries.json"))
                .on("sgv.json", 200, fx("ns_entries.json"));
        FakeClock clk = new FakeClock();
        DataClient dc = new DataClient(h, new KeyValue.Memory(), clk);
        dc.read(s, false);
        clk.t += 10;
        Reading r = dc.read(s, false);
        check(r.cached, "dentro de 45 s viene de caché");
        eq(1, dc.realFetches, "una sola consulta real");
        r = dc.read(s, true);
        check(r.cached, "forzar antes de 15 s no consulta");
        clk.t += 40;   // 50 s
        r = dc.read(s, false);
        check(!r.cached, "pasados 45 s consulta");
        clk.t += 20;
        r = dc.read(s, true);
        check(!r.cached, "forzar tras 15 s consulta");
        eq(3, dc.realFetches, "tres consultas reales");
        Settings s2 = s.copy(); s2.nsUrl = "otro.ns.cl";
        FakeHttp h2 = new FakeHttp().on("otro.ns.cl", 200, fx("ns_entries.json"));
        DataClient dc2 = new DataClient(h2, new KeyValue.Memory(), clk);
        Reading r2 = dc2.read(s2, true);
        check(r2.ok && !r2.cached, "otra configuración no usa la caché anterior");
    }

    static void concurrent() throws Exception {
        final Settings s = new Settings();
        s.source = "ns"; s.nsUrl = "mi.ns.cl";
        FakeHttp h = new FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("sgv.json", 200, fx("ns_entries.json"));
        final DataClient dc = new DataClient(h, new KeyValue.Memory(), new FakeClock());
        Thread[] ts = new Thread[4];
        for (int i = 0; i < ts.length; i++) {
            ts[i] = new Thread(new Runnable() { @Override public void run() { dc.read(s, false); } });
            ts[i].start();
        }
        for (Thread t : ts) t.join();
        eq(1, dc.realFetches, "4 pedidos simultáneos = 1 consulta real");
    }

    static void transientError() throws Exception {
        Settings s = new Settings();
        s.source = "ns"; s.nsUrl = "mi.ns.cl";
        FakeHttp h = new FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("sgv.json", 0, "!io");
        FakeClock clk = new FakeClock();
        DataClient dc = new DataClient(h, new KeyValue.Memory(), clk);
        dc.read(s, false);
        clk.t += 60;
        Reading r = dc.read(s, false);
        check(!r.ok, "falla de red reportada");
        eq(187, r.mgdl, "conserva la última lectura válida");
        eq(1795129440L, r.time, "con su hora original (para decidir si está vieja)");
        check(r.error != null && r.error.length() > 0, "mensaje de error: " + r.error);
        check(!r.isFresh(clk.t + 300, 5), "y queda vieja con el tiempo");
    }

    static void settingsMask() throws Exception {
        Settings s = llu();
        s.nsToken = "tok";
        Map<String, Object> pub = s.toPublicMap();
        eq(Settings.MASK, pub.get("lluPassword"), "contraseña enmascarada");
        eq(Settings.MASK, pub.get("nsToken"), "token enmascarado");
        check(!Json.write(pub).contains("secreta"), "la contraseña no sale");
        Map<String, Object> in = Json.obj(Json.parse("{\"lluPassword\":\"\",\"patientName\":\"Abuela\"}"));
        Settings m = s.merged(in);
        eq("secreta", m.lluPassword, "vacío no borra");
        eq("Abuela", m.patientName, "nombre cambia");
        m = s.merged(Json.obj(Json.parse("{\"lluPassword\":\"" + Settings.MASK + "\",\"nsToken\":\"" + Settings.MASK + "\"}")));
        eq("secreta", m.lluPassword, "máscara no reemplaza");
        eq("tok", m.nsToken, "máscara token no reemplaza");
        m = s.merged(Json.obj(Json.parse("{\"lluPassword\":\"nueva\"}")));
        eq("nueva", m.lluPassword, "contraseña nueva sí reemplaza");
        boolean err = false;
        try { s.merged(Json.obj(Json.parse("{\"low\":190,\"high\":180}"))); } catch (GlucoException e) { err = true; }
        check(err, "rangos incoherentes rechazados");
        m = s.merged(Json.obj(Json.parse("{\"staleMin\":500,\"lluRegion\":\"global\"}")));
        eq(60, m.staleMin, "staleMin acotado");
        eq("auto", m.lluRegion, "global = auto");
        KeyValue kv = new KeyValue.Memory();
        m.save(kv);
        eq("secreta", Settings.load(kv).lluPassword, "guardar/cargar");
    }

    static void ranges() {
        Settings s = new Settings();
        eq(Ranges.URG_LOW, Ranges.classify(55, s), "55 urgente baja");
        eq(Ranges.LOW, Ranges.classify(56, s), "56 baja");
        eq(Ranges.LOW, Ranges.classify(69, s), "69 baja");
        eq(Ranges.IN_RANGE, Ranges.classify(70, s), "70 en rango");
        eq(Ranges.IN_RANGE, Ranges.classify(180, s), "180 en rango");
        eq(Ranges.HIGH, Ranges.classify(181, s), "181 alta");
        eq(Ranges.HIGH, Ranges.classify(249, s), "249 alta");
        eq(Ranges.URG_HIGH, Ranges.classify(250, s), "250 urgente alta");
    }

    static void demo() {
        Settings s = new Settings();
        String[] sc = {"rango", "baja", "urgbaja", "alta", "urgalta"};
        int[] exp = {Ranges.IN_RANGE, Ranges.LOW, Ranges.URG_LOW, Ranges.HIGH, Ranges.URG_HIGH};
        for (int i = 0; i < sc.length; i++) {
            Reading r = Demo.generate(sc[i], NOW);
            eq(exp[i], Ranges.stateOf(r, s, NOW), "demo " + sc[i]);
            check(r.history.size() > 100, "demo con historial");
        }
        Reading r = Demo.generate("sindatos", NOW);
        eq(Ranges.STALE, Ranges.stateOf(r, s, NOW), "demo sin datos = viejo");
        check("demo".equals(r.source), "fuente demo");
    }

    static void contract() throws Exception {
        Reading r = Demo.generate("alta", NOW);
        Map<String, Object> m = Json.obj(Json.parse(r.toJson(NOW, 5)));
        String[] keys = {"ok", "mgdl", "trend", "arrow", "trendText", "time", "ageMin", "stale", "patient", "source", "sourceName", "demo", "history", "error", "fetchedAt", "cached"};
        for (String k : keys) check(m.containsKey(k), "clave del contrato: " + k);
        eq("↗", m.get("arrow"), "flecha en el contrato");
        eq(Boolean.TRUE, m.get("demo"), "demo marcado");
        Map<String, Object> p = Json.obj(Json.arr(m, "history").get(0));
        check(p.containsKey("t") && p.containsKey("v"), "historial {t,v}");
    }

    static void miniPolicy() {
        // {esTV, API, tieneFunción, esperado}
        Object[][] casos = {
                {true, 34, true, "pip"},          // TV Android 14 con PiP -> PiP nativo
                {true, 35, true, "pip"},
                {true, 34, false, "overlay"},     // TV 14 sin la función -> ventana flotante
                {true, 33, true, "overlay"},      // TV Android 13 que declara PiP -> ventana flotante
                {true, 30, true, "overlay"},      // TCL Android TV 11
                {true, 30, false, "overlay"},
                {true, 26, true, "overlay"},
                {true, 22, false, "overlay"},
                {false, 26, true, "pip"},         // teléfono Android 8 con PiP
                {false, 34, true, "pip"},
                {false, 29, false, "overlay"},    // teléfono sin la función
                {false, 25, true, "overlay"},     // Android 7.1: PiP de teléfono no existe -> flotante
                {false, 24, false, "overlay"},    // Android 7
                {false, 23, false, "overlay"},    // Android 6
                {false, 22, false, "overlay"},    // Android 5.1
                {false, 21, false, "overlay"},    // Android 5.0
        };
        for (Object[] c : casos) {
            String m = MiniPolicy.mode((Boolean) c[0], (Integer) c[1], (Boolean) c[2], true);
            eq(c[3], m, (((Boolean) c[0]) ? "TV" : "teléfono") + " API " + c[1] + (((Boolean) c[2]) ? " con" : " sin") + " PiP");
        }
        eq("overlay-permiso", MiniPolicy.mode(true, 30, true, false), "TV 11 sin permiso de superposición");
        eq("pip", MiniPolicy.mode(true, 34, true, false), "PiP no necesita el permiso");
        eq("overlay-permiso", MiniPolicy.mode(false, 23, false, false), "teléfono 6 sin permiso");
        check(MiniPolicy.reason(true, 30, true).contains("Android 13 o anterior"), "motivo TV <= 13");
        check(MiniPolicy.reason(false, 26, true).contains("Picture-in-Picture"), "motivo PiP");
    }

    static void startPolicy() {
        check(!StartPolicy.canOpenOnBoot(false, 21, true), "apagado por defecto");
        check(StartPolicy.canOpenOnBoot(true, 21, false), "Android 5 abre sin permiso");
        check(StartPolicy.canOpenOnBoot(true, 28, false), "Android 9 abre sin permiso");
        check(!StartPolicy.canOpenOnBoot(true, 29, false), "Android 10 sin permiso no puede");
        check(StartPolicy.canOpenOnBoot(true, 30, true), "Android 11 con permiso sí");
    }

    static void tonal() throws Exception {
        Map<String, Object> ctl = Json.obj(Json.parse(fx("tonos.json")));
        List<Object> casos = Json.arr(ctl, "tonos");
        check(casos != null && casos.size() >= 100, "archivo de control de tonos");
        for (Object o : casos) {
            Map<String, Object> c = Json.obj(o);
            int seed = (int) Long.parseLong(Json.str(c, "semilla").substring(1), 16) | 0xFF000000;
            int t = Json.num(c, "tono").intValue();
            int got = Tonal.tone(seed, t, Json.num(c, "croma"));
            String hex = String.format("#%06X", got & 0xFFFFFF);
            eq(Json.str(c, "esperado"), hex, "tono " + t + " de " + Json.str(c, "semilla") + " igual que la web");
        }
        // Las paletas de Java son las mismas que las de la web
        Map<String, Object> pal = Json.obj(ctl, "paletas");
        String[] nombres = {"estandar", "daltonismo", "pastel"};
        int[][] java = {Apariencia.ESTANDAR, Apariencia.DALTONISMO, Apariencia.PASTEL};
        for (int i = 0; i < nombres.length; i++) {
            List<Object> sem = Json.arr(Json.obj(pal, nombres[i]), "semillas");
            for (int j = 0; j < 5; j++) eq(sem.get(j), String.format("#%06X", java[i][j] & 0xFFFFFF), "paleta " + nombres[i] + " color " + j);
            Settings s = new Settings(); s.palette = nombres[i];
            eq(Json.num(Json.obj(pal, nombres[i]), "croma"), Apariencia.croma(s), "croma de " + nombres[i]);
        }
        // Ventana flotante: contraste en todas las paletas × modo × alto contraste × estado
        String[] paletas = {"estandar", "daltonismo", "pastel", "personalizada"};
        int combos = 0;
        for (String p : paletas) for (int osc = 0; osc < 2; osc++) for (int ac = 0; ac < 2; ac++) for (int st = 0; st <= Ranges.STALE; st++) {
            Settings s = new Settings();
            s.palette = p; s.highContrast = ac == 1;
            s.customColors = "#808080,#110000,#FFFFEE,#00FF00,#0000FF";
            int[] sc = GlucoseViewScheme.of(st, s, osc == 1);
            double minimo = ac == 1 ? 7.0 : (st == Ranges.STALE ? 4.5 : 7.0);
            double cv = Tonal.contrast(sc[1], sc[0]), ct = Tonal.contrast(sc[2], sc[0]);
            check(cv >= minimo, "ventana flotante " + p + (osc == 1 ? " oscuro" : " claro") + (ac == 1 ? " AC" : "") + " estado " + st + ": valor " + cv);
            check(ct >= (ac == 1 ? 7.0 : 4.5), "ventana flotante " + p + (osc == 1 ? " oscuro" : " claro") + (ac == 1 ? " AC" : "") + " estado " + st + ": texto " + ct);
            combos++;
        }
        eq(96, combos, "combinaciones de la ventana flotante (4 paletas × 2 modos × 2 contrastes × 6 estados)");
    }

    static void apariencia() throws Exception {
        check(Apariencia.esOscuro("oscuro", 34, false, 720, "07:00", "20:00"), "oscuro fijo");
        check(!Apariencia.esOscuro("claro", 34, true, 120, "07:00", "20:00"), "claro fijo");
        check(Apariencia.esOscuro("auto", 29, true, 720, "07:00", "20:00"), "Android 10 sigue al sistema");
        check(!Apariencia.esOscuro("auto", 33, false, 1380, "07:00", "20:00"), "Android 13 sistema claro de noche");
        check(!Apariencia.esOscuro("auto", 28, true, 720, "07:00", "20:00"), "Android 9: horario, ignora el sistema");
        check(Apariencia.esOscuro("auto", 21, null, 21 * 60, "07:00", "20:00"), "Android 5: 21:00 oscuro");
        check(!Apariencia.esOscuro("auto", 21, null, 7 * 60, "07:00", "20:00"), "07:00 claro");
        check(Apariencia.esOscuro("auto", 21, null, 20 * 60, "07:00", "20:00"), "20:00 oscuro");
        check(!Apariencia.esOscuro("auto", 21, null, 23 * 60, "22:00", "06:00"), "horario que cruza medianoche");
        eq("112", Apariencia.textoValor(112, "mgdl"), "mg/dL");
        eq("6,2", Apariencia.textoValor(112, "mmol"), "mmol/L con coma");
        eq("10,0", Apariencia.textoValor(180, "mmol"), "un decimal siempre");
        eq("3,1", Apariencia.textoValor(55, "mmol"), "55 mg/dL");
        eq("-,-", Apariencia.textoValor(null, "mmol"), "sin valor");
        eq("mmol/L", Apariencia.nombreUnidad("mmol"), "nombre de unidad");
        check(Apariencia.parseColores("#FF0000,#00ff00,#0000FF,#123456,#ABCDEF") != null, "colores válidos");
        check(Apariencia.parseColores("#FF0000,#00FF00") == null, "faltan colores");
        check(Apariencia.parseColores("rojo,#00FF00,#0000FF,#123456,#ABCDEF") == null, "color inválido");
        Settings s = new Settings();
        s.palette = "personalizada"; s.customColors = "malo";
        eq(Apariencia.ESTANDAR[0], Apariencia.semillas(s)[0], "personalizada inválida cae a la estándar");
        eq(Apariencia.NEUTRA, Apariencia.semilla(Ranges.STALE, s), "dato viejo neutro");
        Settings m = new Settings().merged(Json.obj(Json.parse("{\"style\":\"ios\",\"appearanceMode\":\"auto\",\"palette\":\"daltonismo\",\"highContrast\":true,\"numberSize\":\"enorme\",\"units\":\"mmol\",\"lightFrom\":\"6:30\"}")));
        check("ios".equals(m.style) && "auto".equals(m.appearanceMode) && "daltonismo".equals(m.palette) && m.highContrast
                && "enorme".equals(m.numberSize) && "mmol".equals(m.units) && "06:30".equals(m.lightFrom), "ajustes de apariencia");
        Settings m2 = new Settings().merged(Json.obj(Json.parse("{\"style\":\"windows\",\"units\":\"kg\"}")));
        check("material".equals(m2.style) && "mgdl".equals(m2.units), "valores desconocidos se ignoran");
        boolean err = false;
        try { new Settings().merged(Json.obj(Json.parse("{\"customColors\":\"#FFF\"}"))); } catch (GlucoException e) { err = true; }
        check(err, "colores personalizados inválidos rechazados");
        KeyValue kv = new KeyValue.Memory();
        m.save(kv);
        Settings l = Settings.load(kv);
        check("ios".equals(l.style) && l.highContrast && "mmol".equals(l.units), "guardar/cargar apariencia");
    }

    static void settingsNew() throws Exception {
        Settings s = new Settings();
        check(s.burnIn, "protección contra quemado activada por defecto");
        check(!s.openOnBoot, "abrir al encender apagado por defecto");
        Settings m = s.merged(Json.obj(Json.parse("{\"burnIn\":false,\"openOnBoot\":true}")));
        KeyValue kv = new KeyValue.Memory();
        m.save(kv);
        Settings l = Settings.load(kv);
        check(!l.burnIn && l.openOnBoot, "guardar/cargar opciones nuevas");
        eq(Boolean.FALSE, l.toPublicMap().get("burnIn"), "contrato expone burnIn");
    }
}
