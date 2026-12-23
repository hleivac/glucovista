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
            // devicestatus es opcional: si la prueba no lo programó, responde como un Nightscout sin esa colección
            boolean ds = url.contains("/api/v1/devicestatus.json");
            if (ds && (script.isEmpty() || !script.get(0)[0].contains("devicestatus"))) return new Response(404, "Not found");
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
                "miniPolicy", "startPolicy", "tonal", "apariencia", "settingsNew", "staleAuto", "nsBomba", "lluSensor", "historial", "familia", "lluFamilia", "widgetTexto", "brisaNoche251",
                "secretos", "secretosClavePerdida", "alertasEpisodios", "alertasRepeticion", "alertasSilencio", "alertasEntendido", "miniAuto250", "alertasSinDatos", "alertasCaida", "alertasAjustes", "sonidos",
                // Regresión de la revisión de seguridad (casos tomados de las pruebas de concepto)
                "regH04NaN", "regH05Anidado", "regH10Futuro", "regI05Numeros", "regH18Colores", "regH12Destino",
                "regH11Owner", "regH17Sellos", "regH14Http", "regH13Raices", "regH06Goteo", "regH05Cuerpo", "regAlertasInvalidas",
                "ventanaColoresWeb", "ventanaContraste", "ventanaPosicion", "ventanaAjustes",
                "salidaMiniatura", "notifPorDefecto", "actualizacionDesde231",
                "actVersiones", "actHosts", "actRelease", "actInfo", "actEstados", "actFrecuencia", "actVerificar",
                "ventanaColocacion", "ventanaMigracionPosicion"};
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

    /** Historial local: guarda 50 h sin duplicados, se reinicia con otra cuenta y estima el reservorio. */
    static void historial() throws Exception {
        KeyValue kv = new KeyValue.Memory();
        Historial h = new Historial(kv);
        // Viene apagado: no guarda nada hasta que se enciende
        Reading r0 = new Reading(); r0.ok = true; r0.time = NOW; r0.mgdl = 100;
        check(!h.activo(), "historial: viene apagado");
        h.agregar("a", r0, NOW);
        check(kv.get("hist.glu", null) == null && Json.arr(h.mapa(0).get("glu")).isEmpty(), "historial: apagado no guarda nada");
        // Lo guardado antes (versión de prueba que lo traía encendido) se borra si sigue apagado
        kv.put("hist.glu", NOW + ",120"); kv.put("hist.id", "a");
        check(Json.arr(h.mapa(0).get("glu")).isEmpty() && kv.get("hist.glu", null) == null, "historial: lo guardado sin permiso se borra");
        h.activar(true);
        long t = NOW;
        Reading r = new Reading();
        r.ok = true; r.time = t; r.mgdl = 120;
        for (int i = 1; i <= 150; i++) r.history.add(new long[]{t - i * 300L, 100 + i % 50});   // 12,5 h cada 5 min
        h.agregar("a", r, t);
        java.util.List<Object> glu = Json.arr(h.mapa(0).get("glu"));
        eq(151, glu.size(), "historial: 150 puntos + la lectura actual");
        // la misma lectura otra vez y una de 1 min después no duplican
        Reading r2 = new Reading(); r2.ok = true; r2.time = t + 60; r2.mgdl = 121;
        h.agregar("a", r, t); h.agregar("a", r2, t + 60);
        eq(151, Json.arr(h.mapa(0).get("glu")).size(), "historial: sin duplicados (un punto cada 4 min)");
        Reading r3 = new Reading(); r3.ok = true; r3.time = t + 300; r3.mgdl = 125;
        h.agregar("a", r3, t + 300);
        eq(152, Json.arr(h.mapa(0).get("glu")).size(), "historial: 5 min después sí se agrega");
        // 60 h después solo queda lo de las últimas 50 h
        Reading r4 = new Reading(); r4.ok = true; r4.time = t + 60 * 3600; r4.mgdl = 130;
        h.agregar("a", r4, t + 60 * 3600);
        eq(1, Json.arr(h.mapa(0).get("glu")).size(), "historial: se recorta a 50 h");
        // valores imposibles o del futuro no entran
        Reading r5 = new Reading(); r5.ok = true; r5.time = t + 61 * 3600; r5.mgdl = 5;
        r5.history.add(new long[]{t + 70 * 3600, 150});
        h.agregar("a", r5, t + 61 * 3600);
        eq(1, Json.arr(h.mapa(0).get("glu")).size(), "historial: sin valores imposibles ni del futuro");
        // otra cuenta: se empieza de cero
        Reading r6 = new Reading(); r6.ok = true; r6.time = t + 62 * 3600; r6.mgdl = 140;
        h.agregar("b", r6, t + 62 * 3600);
        java.util.List<Object> otra = Json.arr(h.mapa(0).get("glu"));
        check(otra.size() == 1 && ((Number) ((java.util.List<?>) otra.get(0)).get(1)).intValue() == 140, "historial: otra cuenta empieza de cero");
        // lectura fallida no agrega
        h.agregar("b", Reading.failure("llu", "x", t), t + 62 * 3600);
        eq(1, Json.arr(h.mapa(0).get("glu")).size(), "historial: una lectura fallida no agrega");
        // reservorio: un punto cada 30 min y la recarga al tiro
        Historial hr = new Historial(new KeyValue.Memory());
        hr.activar(true);
        long b = NOW;
        double[] u = {100, 99.5, 99, 90, 200};
        long[] dt = {0, 600, 1800, 3600, 3700};
        for (int i = 0; i < u.length; i++) {
            Reading x = new Reading(); x.ok = true; x.time = b + dt[i]; x.mgdl = 110; x.reservoir = u[i]; x.pumpAt = b + dt[i];
            hr.agregar("p", x, b + dt[i]);
        }
        java.util.List<Object> res = Json.arr(hr.mapa(0).get("res"));
        eq(4, res.size(), "reservorio: cada 30 min más la recarga");
        check(((Number) ((java.util.List<?>) res.get(3)).get(1)).doubleValue() == 200.0, "reservorio: la recarga se anota");
        // olvidar
        hr.borrar();
        eq(0, Json.arr(hr.mapa(0).get("res")).size(), "historial: borrar");
        // Apagado: borra lo guardado y no vuelve a guardar hasta encenderlo
        Historial ho = new Historial(new KeyValue.Memory());
        ho.activar(true);
        Reading g = new Reading(); g.ok = true; g.time = NOW; g.mgdl = 110;
        ho.agregar("p", g, NOW);
        ho.activar(false);
        check(!ho.activo() && Json.arr(ho.mapa(0).get("glu")).isEmpty(), "historial: apagar borra");
        ho.agregar("p", g, NOW);
        eq(0, Json.arr(ho.mapa(0).get("glu")).size(), "historial: apagado no guarda");
        ho.activar(true);
        ho.agregar("p", g, NOW);
        eq(1, Json.arr(ho.mapa(0).get("glu")).size(), "historial: encendido vuelve a guardar");
        // Reservorio con su propia ventana
        eq(0, Json.arr(hr.mapa(NOW, NOW + 999999).get("res")).size(), "historial: ventana propia del reservorio");
        // Cifrado: con SecretKeyValue la glucosa no queda en texto plano
        KeyValue base = new KeyValue.Memory();
        Historial hc = new Historial(new SecretKeyValue(base, new FakeBox(), Historial.SECRETOS));
        hc.activar(true);
        hc.agregar("p", g, NOW);
        String crudo = base.get("hist.glu", "");
        check(crudo.startsWith(SecretKeyValue.PREFIJO) && !crudo.contains(NOW + ",110"), "historial: cifrado en el equipo");
        eq(1, Json.arr(hc.mapa(0).get("glu")).size(), "historial: se lee descifrado");
        Settings s1 = new Settings(); s1.source = "llu"; s1.lluEmail = "A@b.cl"; s1.lluPassword = "x";
        Settings s2 = s1.copy(); s2.lluPassword = "otra";
        check(s1.identidad().equals(s2.identidad()), "cambiar la clave no borra el historial");
        Settings s3 = s1.copy(); s3.lluEmail = "c@d.cl";
        check(!s1.identidad().equals(s3.identidad()), "otra cuenta tiene otro historial");
    }

    /** Nightscout: IOB, COB, reservorio y batería desde devicestatus (Loop, AAPS y Medtronic), solo si son recientes. */
    static void nsBomba() throws Exception {
        long t = NOW;
        String loop = "[{\"created_at\":\"" + iso(t - 120) + "\",\"loop\":{\"iob\":{\"iob\":1.35},\"cob\":{\"cob\":22}}},"
                + "{\"created_at\":\"" + iso(t - 200) + "\",\"pump\":{\"reservoir\":84.5,\"battery\":{\"percent\":40}}}]";
        Reading r = new Reading();
        Nightscout.parseDeviceStatus(loop, r, t);
        check(r.iob != null && Math.abs(r.iob - 1.35) < 1e-9, "Loop: IOB");
        check(r.cob != null && r.cob == 22, "Loop: COB");
        check(r.reservoir != null && r.reservoir == 84.5, "reservorio de otro registro");
        eq(40, r.pumpBattery, "batería de la bomba");
        eq(t - 120, r.pumpAt, "hora del estado = el registro más nuevo usado");

        String aaps = "[{\"created_at\":\"" + iso(t - 60) + "\",\"openaps\":{\"iob\":[{\"iob\":-0.4}],\"suggested\":{\"COB\":5}}}]";
        Reading a = new Reading();
        Nightscout.parseDeviceStatus(aaps, a, t);
        check(a.iob != null && a.iob == -0.4, "AAPS: IOB en arreglo (puede ser negativa)");
        check(a.cob != null && a.cob == 5, "AAPS: COB de suggested");

        String mdt = "[{\"created_at\":\"" + iso(t - 300) + "\",\"pump\":{\"iob\":{\"bolusiob\":2.1},\"reservoir\":120,\"battery\":{\"percent\":75}}}]";
        Reading m = new Reading();
        Nightscout.parseDeviceStatus(mdt, m, t);
        check(m.iob != null && m.iob == 2.1 && m.reservoir == 120 && m.pumpBattery == 75, "Medtronic (CareLink): bolusiob, reservorio y batería");
        check(m.cob == null, "Medtronic: sin COB");

        Reading v = new Reading();
        Nightscout.parseDeviceStatus("[{\"created_at\":\"" + iso(t - 3600) + "\",\"loop\":{\"iob\":{\"iob\":3}}}]", v, t);
        check(v.iob == null && v.pumpAt == null, "estado de hace 1 h: no se muestra");
        Reading f = new Reading();
        Nightscout.parseDeviceStatus("[{\"created_at\":\"" + iso(t + 3600) + "\",\"loop\":{\"iob\":{\"iob\":3}}}]", f, t);
        check(f.iob == null, "estado del futuro: no se muestra");
        Reading x = new Reading();
        Nightscout.parseDeviceStatus("[{\"created_at\":\"" + iso(t) + "\",\"loop\":{\"iob\":{\"iob\":\"NaN\"},\"cob\":{\"cob\":-4}},\"pump\":{\"battery\":{\"percent\":250},\"reservoir\":\"50+\"}}]", x, t);
        check(x.iob == null && x.cob == null && x.pumpBattery == null && x.reservoir == null, "valores imposibles o no numéricos: se descartan");
        Reading b = new Reading();
        Nightscout.parseDeviceStatus("<html>no</html>", b, t);
        check(b.iob == null, "respuesta no JSON: sin datos y sin error");

        eq(1795129620L - 0, Nightscout.isoUtc("2026-11-19T23:07:00Z"), "ISO con Z");
        eq(1795129620L, Nightscout.isoUtc("2026-11-19T20:07:00.123-03:00"), "ISO con desfase y milisegundos");
        eq(null, Nightscout.isoUtc("2026-13-40T99:00:00Z"), "ISO imposible");

        // Flujo completo: la glucosa llega aunque devicestatus falle, y los datos llegan al contrato JSON
        Settings s = new Settings();
        s.source = "ns"; s.nsUrl = "mi.ns.cl"; s.nsToken = "t0k";
        FakeHttp h = new FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("devicestatus.json?count=6&token=t0k", 200, loop);
        Reading ok = new DataClient(h, new KeyValue.Memory(), new FakeClock()).read(s, false);
        check(ok.ok && ok.iob != null && ok.reservoir != null, "lectura con datos de bomba");
        Map<String, Object> mp = ok.toMap(NOW, 10);
        check(mp.containsKey("iob") && mp.containsKey("cob") && mp.containsKey("reservoir") && mp.containsKey("pumpBattery"), "contrato con datos de bomba");
        FakeHttp h2 = new FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("devicestatus", 0, "!io");
        Reading sin = new DataClient(h2, new KeyValue.Memory(), new FakeClock()).read(s, false);
        check(sin.ok && sin.mgdl != null && sin.iob == null, "devicestatus caído: glucosa igual, sin bomba");
        FakeHttp h3 = new FakeHttp().on("sgv.json", 200, fx("ns_entries.json")).on("devicestatus", 401, "{}");
        Reading prohibido = new DataClient(h3, new KeyValue.Memory(), new FakeClock()).read(s, false);
        check(prohibido.ok && prohibido.iob == null, "token sin permiso para devicestatus: glucosa igual");
    }

    static String iso(long t) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(t * 1000));
    }

    /** LibreLinkUp: inicio del sensor desde connection.sensor.a o activeSensors, validado. */
    static void lluSensor() throws Exception {
        long t = NOW;
        Map<String, Object> data = Json.obj(Json.parse("{\"connection\":{\"sensor\":{\"sn\":\"X\",\"a\":" + (t - 9 * 86400) + "}}}"));
        eq(t - 9 * 86400, LibreLinkUp.sensorStartOf(data, Json.obj(data, "connection"), t), "sensor.a en la conexión");
        data = Json.obj(Json.parse("{\"connection\":{},\"activeSensors\":[{\"sensor\":{\"a\":" + (t - 20 * 86400) + "}},{\"sensor\":{\"a\":" + (t - 3 * 86400) + "}}]}"));
        eq(t - 3 * 86400, LibreLinkUp.sensorStartOf(data, Json.obj(data, "connection"), t), "respaldo: el más nuevo de activeSensors");
        data = Json.obj(Json.parse("{\"connection\":{\"sensor\":{\"a\":" + (t - 40 * 86400) + "}}}"));
        eq(null, LibreLinkUp.sensorStartOf(data, Json.obj(data, "connection"), t), "más de 30 días: no creíble");
        data = Json.obj(Json.parse("{\"connection\":{\"sensor\":{\"a\":" + (t + 86400) + "}}}"));
        eq(null, LibreLinkUp.sensorStartOf(data, Json.obj(data, "connection"), t), "en el futuro: no creíble");
        eq(t - 86400, Reading.sensorStartValido((double) (t - 86400) * 1000, t), "en milisegundos");
        eq(null, LibreLinkUp.sensorStartOf(null, null, t), "sin datos");
        Reading r = new Reading();
        r.sensorStart = t - 86400;
        eq(t - 86400, r.copy().sensorStart, "copy conserva el sensor");
        eq(t - 86400, r.toMap(t, 5).get("sensorStart"), "contrato con el sensor");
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

    /** Familia: todas las personas de la cuenta y elegir cuál se ve en la pantalla principal. */
    static void lluFamilia() throws Exception {
        FakeHttp h = new FakeHttp()
                .on("/llu/auth/login", 200, fx("llu_login_ok.json"))
                .on("/llu/connections", 200, fx("llu_connections.json"));
        KeyValue kv = new KeyValue.Memory();
        FakeClock clk = new FakeClock();
        DataClient dc = new DataClient(h, kv, clk);
        java.util.List<LibreLinkUp.Persona> fam = dc.familiaLlu(llu());
        eq(2, fam.size(), "familia: dos personas");
        check(!fam.get(0).r.ok && "Sin Sensor".equals(fam.get(0).r.patient), "familia: persona sin lecturas");
        check(fam.get(1).r.ok && fam.get(1).r.mgdl == 139 && "Ana Rojas".equals(fam.get(1).r.patient), "familia: lectura de Ana");
        eq("aaaa1111-0000-4000-8000-000000000001", fam.get(0).id, "familia: id");
        // Elegir a la persona sin sensor: la consulta principal la respeta aunque no tenga lecturas en la lista
        String idAntes = dc.identidadHistorial(llu());
        dc.elegirLlu("aaaa1111-0000-4000-8000-000000000001");
        check(!idAntes.equals(dc.identidadHistorial(llu())), "otra persona de LibreLinkUp tiene otro historial (no se mezclan)");
        eq("aaaa1111-0000-4000-8000-000000000001", kv.get("llu.patient", ""), "elegir: queda como principal");
        clk.t += 2 * 3600;   // fuerza a releer la lista de conexiones
        FakeHttp h2 = new FakeHttp()
                .on("/llu/connections", 200, fx("llu_connections.json"))
                .on("/llu/connections/aaaa1111-0000-4000-8000-000000000001/graph", 200, fx("llu_graph.json"));
        new DataClient(h2, kv, clk).read(llu(), false);
        check(h2.calls.get(1).url.contains("aaaa1111"), "elegir: se mantiene al releer la lista");
        boolean malo = false;
        try { dc.elegirLlu("../x"); } catch (GlucoException e) { malo = true; }
        check(malo, "elegir: id inválido rechazado");
    }

    /** Widgets: delta de 5 min (mismo criterio que la interfaz), textos y aviso al repintar. */
    /** 2.5.1: solo la apariencia de fábrica antigua (Material oscuro, todo lo demás de fábrica) pasa a Brisa noche. */
    static void brisaNoche251() throws Exception {
        KeyValue kv = new KeyValue.Memory();
        Settings viejo = new Settings();                  // lo que guardaba la 2.5.0 sin que nadie tocara Apariencia
        viejo.style = "material"; viejo.appearanceMode = "oscuro";
        viejo.save(kv);
        check(Settings.pasarABrisaNoche(kv), "apariencia de fábrica antigua: pasa a Brisa noche");
        KeyValue soloEstilo = new KeyValue.Memory(); soloEstilo.put("style", "material");
        check(Settings.pasarABrisaNoche(soloEstilo), "solo el estilo guardado (resto de fábrica): pasa");
        String[][] elegidos = {{"appearanceMode", "claro"}, {"appearanceMode", "auto"}, {"palette", "daltonismo"}, {"highContrast", "1"},
                {"numberSize", "grande"}, {"customColors", "#000000,#111111,#222222,#333333,#444444"}};
        for (String[] e : elegidos) {
            KeyValue k = new KeyValue.Memory();
            viejo.save(k);
            k.put(e[0], e[1]);
            check(!Settings.pasarABrisaNoche(k), "se respeta lo elegido: " + e[0] + "=" + e[1]);
        }
        for (String st : new String[]{"ios", "aurora", "instrumento", "capas", "curva", "brisa"}) {
            KeyValue k = new KeyValue.Memory(); k.put("style", st);
            check(!Settings.pasarABrisaNoche(k), "se respeta el estilo " + st);
        }
        check(!Settings.pasarABrisaNoche(new KeyValue.Memory()), "instalación nueva: nada que migrar (ya parte en Brisa noche)");
    }

        static void widgetTexto() throws Exception {
        long t = NOW;
        Reading r = new Reading();
        r.ok = true; r.mgdl = 112; r.time = t; r.trend = 0;
        r.history.add(new long[]{t - 600, 120});
        r.history.add(new long[]{t - 300, 116});
        r.history.add(new long[]{t, 112});
        eq(-4.0, WidgetTexto.delta5(r), "delta de 5 min");
        eq("\u22124", WidgetTexto.textoDelta(WidgetTexto.delta5(r), "mgdl"), "delta en mg/dL");
        eq("+0,2", WidgetTexto.textoDelta(4.0, "mmol"), "delta en mmol/L");
        eq("\u00B10", WidgetTexto.textoDelta(0.3, "mgdl"), "delta cero");
        eq("", WidgetTexto.textoDelta(null, "mgdl"), "sin delta");
        Reading sin = new Reading(); sin.ok = true; sin.mgdl = 100; sin.time = t; sin.history.add(new long[]{t - 1200, 90});
        eq(null, WidgetTexto.delta5(sin), "sin lectura de hace ~5 min no hay delta");
        Settings s = new Settings();
        int st = Ranges.stateOf(r, s, t);
        eq("\u22124 \u00B7 en rango", WidgetTexto.pie(r, st, t, "mgdl", false), "pie chico: delta y rango (como el diseño)");
        eq("mg/dL \u00B7 \u22124", WidgetTexto.pie(r, st, t, "mgdl", true), "pie con gráfico: unidad y delta");
        eq("hace 24 min", WidgetTexto.pie(r, Ranges.STALE, t + 24 * 60, "mgdl", false), "pie de dato viejo");
        eq("\u22124 \u00B7 ahora", WidgetTexto.pie(r, Ranges.URG_LOW, t, "mgdl", false), "pie urgente: delta y edad");
        String[] cab = WidgetTexto.cabecera(r, st, t + 60, "Trini", "18:57", false);
        eq("Trini", cab[0], "cabecera chica: nombre"); eq("1 min", cab[1], "cabecera chica: edad corta");
        eq("Trini \u00B7 18:57", WidgetTexto.cabecera(r, st, t, "Trini", "18:57", true)[0], "cabecera con gráfico: nombre y hora");
        eq("URGENTE BAJA", WidgetTexto.cabecera(r, Ranges.URG_LOW, t, "Trini", "18:57", false)[0], "cabecera urgente: el rango");
        eq("Sin datos", WidgetTexto.cabecera(r, Ranges.STALE, t, "Trini", "18:57", false)[0], "cabecera de dato viejo");
        eq("Trinidad", WidgetTexto.primerNombre(" Trinidad Rojas "), "primer nombre");
        eq("", WidgetTexto.primerNombre(null), "sin nombre");
        // El cliente avisa después de cada consulta real (no con la caché) y guarda la última buena
        final java.util.List<Reading> avisos = new java.util.ArrayList<Reading>();
        FakeClock clk = new FakeClock();
        DataClient dc = new DataClient(new FakeHttp(), new KeyValue.Memory(), clk);
        dc.setEscucha(new DataClient.Escucha() { @Override public void nueva(Reading x) { avisos.add(x); } });
        Settings demo = new Settings(); demo.source = "demo";
        dc.read(demo, false);
        dc.read(demo, false);
        eq(1, avisos.size(), "aviso solo con consulta real");
        check(dc.ultima() != null && dc.ultima().ok, "última lectura buena disponible sin candado");
        dc.olvidar();
        eq(null, dc.ultima(), "olvidar borra la última lectura");
    }

    /** Personas extra de Nightscout: validación, máximo y quitar. */
    static void familia() throws Exception {
        KeyValue kv = new KeyValue.Memory();
        Familia f = new Familia(kv);
        f.agregar("Tomás", "tomas.ejemplo.cl/", "tok-1");
        eq(1, f.lista().size(), "familia: agregada");
        eq("https://tomas.ejemplo.cl", f.lista().get(0).url, "familia: dirección normalizada");
        eq("tok-1", kv.get("f0.token", ""), "familia: token guardado (cifrado por SecretKeyValue en el equipo)");
        String[] malos = {"", "no es url", "http://publico.ejemplo.cl"};
        for (String u : malos) {
            boolean e = false;
            try { f.agregar("X", u, u.startsWith("http://") ? "tok" : ""); } catch (GlucoException x) { e = true; }
            check(e, "familia: rechaza «" + u + "»");
        }
        boolean dup = false;
        try { f.agregar("Otra", "https://TOMAS.ejemplo.cl", ""); } catch (GlucoException x) { dup = true; }
        check(dup, "familia: sin duplicados");
        boolean sinNombre = false;
        try { f.agregar("  ", "https://a.cl", ""); } catch (GlucoException x) { sinNombre = true; }
        check(sinNombre, "familia: nombre obligatorio");
        f.agregar("Rosa", "http://192.168.1.5:1337", "tok-local");
        f.agregar("C", "https://c.cl", "");
        f.agregar("D", "https://d.cl", "");
        boolean lleno = false;
        try { f.agregar("E", "https://e.cl", ""); } catch (GlucoException x) { lleno = true; }
        check(lleno, "familia: máximo 4");
        f.quitar(0);
        eq(3, f.lista().size(), "familia: quitar");
        eq("Rosa", f.lista().get(0).nombre, "familia: las demás suben");
        eq("tok-local", kv.get("f0.token", ""), "familia: el token sube con su persona");
        eq("", kv.get("f3.url", ""), "familia: el último lugar queda libre");
        f.borrarTodo();
        check(f.lista().isEmpty() && kv.get("f0.token", null) == null, "familia: borrar todo (con tokens)");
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
        check("brisa".equals(m2.style) && "mgdl".equals(m2.units), "valores desconocidos se ignoran");
        check("brisa".equals(Settings.load(new KeyValue.Memory()).style) && "oscuro".equals(Settings.load(new KeyValue.Memory()).appearanceMode), "instalación nueva: Brisa oscuro");
        KeyValue viejo = new KeyValue.Memory(); viejo.put("style", "material");
        check("material".equals(Settings.load(viejo).style), "estilo guardado (material) se respeta al actualizar");
        for (String d : new String[]{"aurora", "instrumento", "capas", "curva", "brisa"})
            check(d.equals(new Settings().merged(Json.obj(Json.parse("{\"style\":\"" + d + "\"}"))).style), "estilo " + d + " aceptado");
        boolean err = false;
        try { new Settings().merged(Json.obj(Json.parse("{\"customColors\":\"#FFF\"}"))); } catch (GlucoException e) { err = true; }
        check(err, "colores personalizados inválidos rechazados");
        KeyValue kv = new KeyValue.Memory();
        m.save(kv);
        Settings l = Settings.load(kv);
        check("ios".equals(l.style) && l.highContrast && "mmol".equals(l.units), "guardar/cargar apariencia");
    }

    static void staleAuto() throws Exception {
        eq(5, Settings.staleDefault("llu"), "automático LibreLinkUp = 5");
        eq(10, Settings.staleDefault("ns"), "automático Nightscout = 10");
        eq(5, Settings.staleDefault("demo"), "automático DEMO = 5");
        Settings llu = new Settings().merged(Json.obj(Json.parse("{\"source\":\"llu\"}")));
        eq(5, llu.staleMin, "sin elegir: LibreLinkUp 5");
        Settings ns = llu.merged(Json.obj(Json.parse("{\"source\":\"ns\"}")));
        eq(10, ns.staleMin, "sin elegir: al pasar a Nightscout sigue la fuente (10)");
        check(!ns.staleMinSet, "sin elegir no queda fijo");
        Settings fijo = ns.merged(Json.obj(Json.parse("{\"staleMin\":15}")));
        check(fijo.staleMinSet && fijo.staleMin == 15, "elegido 15 queda fijo");
        eq(15, fijo.merged(Json.obj(Json.parse("{\"source\":\"llu\"}"))).staleMin, "elegido: no cambia con la fuente");
        Settings vuelta = fijo.merged(Json.obj(Json.parse("{\"staleMin\":10}")));
        check(vuelta.staleMinSet && vuelta.staleMin == 10, "elegir 10 queda fijo aunque coincida con el automático");
        eq(10, vuelta.merged(Json.obj(Json.parse("{\"source\":\"llu\"}"))).staleMin, "10 elegido no cambia al pasar a LibreLinkUp");
        Settings ns5 = ns.merged(Json.obj(Json.parse("{\"staleMin\":5}")));
        check(ns5.staleMinSet && ns5.staleMin == 5, "Nightscout con 5 elegido explícitamente");
        KeyValue kv = new KeyValue.Memory();
        ns5.save(kv);
        eq(5, Settings.load(kv).staleMin, "5 elegido sobrevive a guardar/cargar");
        eq(Boolean.TRUE, Settings.load(kv).toPublicMap().get("staleMinSet"), "contrato expone staleMinSet");
        KeyValue kv2 = new KeyValue.Memory();
        ns.save(kv2);
        Settings l2 = Settings.load(kv2);
        check(!l2.staleMinSet && l2.staleMin == 10, "automático sobrevive a guardar/cargar");
        // Migración desde la 2.5.0: staleMin guardado sin marca.
        KeyValue v = new KeyValue.Memory();
        v.put("source", "ns"); v.put("staleMin", "5");
        Settings l5 = Settings.load(v);
        check(l5.staleMinSet && l5.staleMin == 5, "2.5.0: Nightscout con 5 guardado se respeta (no se sobrescribe)");
        eq(5, l5.merged(Json.obj(Json.parse("{\"source\":\"llu\"}"))).merged(Json.obj(Json.parse("{\"source\":\"ns\"}"))).staleMin, "2.5.0: el 5 heredado no cambia al cambiar de fuente");
        KeyValue nuevo = new KeyValue.Memory();
        nuevo.put("source", "ns");
        Settings ln = Settings.load(nuevo);
        check(!ln.staleMinSet && ln.staleMin == 10, "instalación nueva con Nightscout: automático 10");
        v.put("staleMin", "20");
        Settings l20 = Settings.load(v);
        check(l20.staleMinSet && l20.staleMin == 20, "2.5.0: valor distinto de 5 se respeta");
        KeyValue w = new KeyValue.Memory();
        w.put("source", "llu"); w.put("staleMin", "5");
        eq(5, Settings.load(w).staleMin, "2.5.0: LibreLinkUp sigue en 5");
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

    // ------------------------------------------------------------------ secretos
    /** Cifrado simulado: XOR + Base64 con una "clave" que se puede perder. */
    static final class FakeBox implements SecretBox {
        int version = 1; boolean disponible = true; int cifrados = 0, descifrados = 0;
        public String encrypt(String plain) throws Unavailable {
            if (!disponible) throw new Unavailable("sin almacén");
            cifrados++;
            StringBuilder b = new StringBuilder("v" + version + ":");
            for (char c : plain.toCharArray()) b.append(String.format("%04x", (int) (c ^ (0x5A + version))));
            return b.toString();
        }
        public String decrypt(String blob) throws KeyLost {
            descifrados++;
            if (!blob.startsWith("v" + version + ":")) throw new KeyLost("clave distinta");
            StringBuilder b = new StringBuilder();
            String h = blob.substring(blob.indexOf(':') + 1);
            for (int i = 0; i < h.length(); i += 4) b.append((char) (Integer.parseInt(h.substring(i, i + 4), 16) ^ (0x5A + version)));
            return b.toString();
        }
        public void reset() { version++; }
    }

    static void secretos() throws Exception {
        SecretKeyValue.limpiarMemoria();
        KeyValue base = new KeyValue.Memory();
        FakeBox box = new FakeBox();
        SecretKeyValue kv = new SecretKeyValue(base, box, "lluPassword", "nsToken", "llu.token");
        kv.put("lluPassword", "clave-secreta");
        kv.put("lluEmail", "a@b.cl");
        check(base.get("lluPassword", "").startsWith(SecretKeyValue.PREFIJO), "se guarda cifrada");
        check(!base.get("lluPassword", "").contains("clave-secreta"), "no queda en texto plano");
        eq("a@b.cl", base.get("lluEmail", ""), "lo no secreto queda igual");
        eq("clave-secreta", kv.get("lluPassword", ""), "ida y vuelta");
        int antes = box.descifrados;
        kv.get("lluPassword", ""); kv.get("lluPassword", "");
        eq(antes, box.descifrados, "caché: no descifra a cada lectura");
        // Settings sobre el almacén cifrado
        Settings s = llu();
        s.nsToken = "tok-ns";
        s.save(kv);
        check(!base.get("nsToken", "").contains("tok-ns"), "token de Nightscout cifrado");
        Settings l = Settings.load(kv);
        eq("secreta", l.lluPassword, "Settings lee la contraseña descifrada");
        eq("tok-ns", l.nsToken, "Settings lee el token descifrado");
        // Migración desde una versión anterior (texto plano)
        KeyValue viejo = new KeyValue.Memory();
        viejo.put("lluPassword", "plana-2.2");
        viejo.put("nsToken", "token-plano");
        viejo.put("llu.token", "jwt-plano");
        SecretKeyValue mig = new SecretKeyValue(viejo, new FakeBox(), "lluPassword", "nsToken", "llu.token");
        eq(3, mig.migrar(), "migra los 3 secretos en texto plano");
        check(viejo.get("lluPassword", "").startsWith(SecretKeyValue.PREFIJO) && viejo.get("llu.token", "").startsWith(SecretKeyValue.PREFIJO), "texto plano reemplazado");
        eq("plana-2.2", mig.get("lluPassword", ""), "valor migrado intacto");
        eq(0, mig.migrar(), "la migración no se repite");
        // Lectura perezosa también migra
        KeyValue v2 = new KeyValue.Memory();
        v2.put("nsToken", "solo-plano");
        SecretKeyValue mig2 = new SecretKeyValue(v2, new FakeBox(), "nsToken");
        eq("solo-plano", mig2.get("nsToken", ""), "lee texto plano antiguo");
        check(v2.get("nsToken", "").startsWith(SecretKeyValue.PREFIJO), "y lo cifra al leerlo");
        // Borrar
        kv.put("lluPassword", "");
        eq("", base.get("lluPassword", ""), "vacío borra");
        // Cifrado no disponible: nunca en texto plano, queda en memoria
        SecretKeyValue.limpiarMemoria();
        KeyValue b3 = new KeyValue.Memory();
        FakeBox roto = new FakeBox(); roto.disponible = false;
        SecretKeyValue sin = new SecretKeyValue(b3, roto, "lluPassword");
        sin.put("lluPassword", "en-memoria");
        eq("", b3.get("lluPassword", ""), "sin almacén: no se escribe");
        eq("en-memoria", sin.get("lluPassword", ""), "sin almacén: disponible en memoria");
        eq("1", b3.get(SecretKeyValue.SIN_CIFRADO, ""), "marca de cifrado no disponible");
        SecretKeyValue.limpiarMemoria();
    }

    static void secretosClavePerdida() throws Exception {
        SecretKeyValue.limpiarMemoria();
        KeyValue base = new KeyValue.Memory();
        FakeBox box = new FakeBox();
        SecretKeyValue kv = new SecretKeyValue(base, box, "lluPassword", "llu.token");
        kv.put("lluPassword", "clave");
        kv.put("llu.token", "jwt");
        kv.put("lluEmail", "a@b.cl");
        // Se pierde la clave (p. ej. cambio de bloqueo de pantalla): otro proceso, sin caché
        box.version = 7;
        SecretKeyValue kv2 = new SecretKeyValue(base, box, "lluPassword", "llu.token");
        eq("", kv2.get("lluPassword", ""), "clave perdida: no falla, devuelve vacío");
        check(kv2.secretosPerdidos(), "marca secretos perdidos");
        eq("", base.get("llu.token", ""), "borra también los demás datos cifrados");
        eq("a@b.cl", base.get("lluEmail", ""), "el correo se conserva");
        Settings s = Settings.load(kv2);
        s.secretLost = kv2.secretosPerdidos();
        s.source = "llu";
        check(s.missingForSource() != null && s.missingForSource().contains("Escríbela de nuevo"), "mensaje claro para volver a escribirla: " + s.missingForSource());
        kv2.put("lluPassword", "nueva");
        check(!kv2.secretosPerdidos(), "al guardar una nueva se quita el aviso");
        eq("nueva", kv2.get("lluPassword", ""), "la nueva se lee bien");
        SecretKeyValue.limpiarMemoria();
    }

    // ------------------------------------------------------------------ alertas
    static Settings alertas() {
        Settings s = new Settings();
        s.source = "ns";
        for (int i = 0; i < 6; i++) s.alertOn[i] = true;
        return s;
    }
    static Reading lect(int mg, Integer trend, long t) {
        Reading r = new Reading(); r.ok = true; r.mgdl = mg; r.trend = trend; r.time = t; r.source = "ns"; return r;
    }

    static void alertasEpisodios() {
        Settings s = alertas();
        AlertEngine.Estado e = new AlertEngine.Estado();
        long t = NOW;
        AlertEngine.Decision d = AlertEngine.evaluar(s, lect(120, 0, t), t, 720, e);
        eq(-1, d.sonar, "en rango: nada suena");
        eq(-1, d.principal, "en rango: sin alerta");
        d = AlertEngine.evaluar(s, lect(68, 0, t + 60), t + 60, 721, e);
        eq(AlertEngine.B, d.sonar, "68: entra en baja y suena");
        d = AlertEngine.evaluar(s, lect(71, 0, t + 120), t + 120, 722, e);
        eq(AlertEngine.B, d.principal, "71: sigue baja por histéresis (< 75)");
        eq(-1, d.sonar, "y no repite enseguida");
        d = AlertEngine.evaluar(s, lect(69, 0, t + 180), t + 180, 723, e);
        eq(-1, d.sonar, "vuelve a 69 en el mismo episodio: no suena de nuevo");
        d = AlertEngine.evaluar(s, lect(76, 0, t + 240), t + 240, 724, e);
        eq(-1, d.principal, "76: sale del episodio");
        d = AlertEngine.evaluar(s, lect(69, 0, t + 300), t + 300, 725, e);
        eq(AlertEngine.B, d.sonar, "episodio nuevo: suena otra vez");
        d = AlertEngine.evaluar(s, lect(54, -1, t + 360), t + 360, 726, e);
        eq(AlertEngine.UB, d.sonar, "54: urgente baja suena");
        check(!d.activas[AlertEngine.B], "urgente baja reemplaza a baja");
        d = AlertEngine.evaluar(s, lect(58, 0, t + 420), t + 420, 727, e);
        eq(AlertEngine.UB, d.principal, "58: sigue urgente baja (histéresis hasta 60)");
        // altas
        AlertEngine.Estado e2 = new AlertEngine.Estado();
        d = AlertEngine.evaluar(s, lect(185, 0, t), t, 720, e2);
        eq(AlertEngine.A, d.sonar, "185: alta");
        d = AlertEngine.evaluar(s, lect(178, 0, t + 60), t + 60, 721, e2);
        eq(AlertEngine.A, d.principal, "178: alta por histéresis (> 175)");
        d = AlertEngine.evaluar(s, lect(255, 1, t + 120), t + 120, 722, e2);
        eq(AlertEngine.UA, d.sonar, "255: urgente alta");
        eq(AlertEngine.UA, d.principal, "urgente alta tiene prioridad");
        // desactivada
        Settings s2 = new Settings();   // solo urgente baja activada por defecto
        AlertEngine.Estado e3 = new AlertEngine.Estado();
        d = AlertEngine.evaluar(s2, lect(65, 0, t), t, 720, e3);
        eq(-1, d.principal, "baja desactivada por defecto");
        d = AlertEngine.evaluar(s2, lect(50, 0, t + 60), t + 60, 721, e3);
        eq(AlertEngine.UB, d.sonar, "urgente baja activada por defecto");
        check(d.mensaje.startsWith("Urgente baja: 50 mg/dL"), "mensaje: " + d.mensaje);
        s2.units = "mmol";
        AlertEngine.Estado e4 = new AlertEngine.Estado();
        d = AlertEngine.evaluar(s2, lect(50, -2, t), t, 720, e4);
        check(d.mensaje.startsWith("Urgente baja: 2,8 mmol/L"), "mensaje en mmol/L: " + d.mensaje);
    }

    static void alertasRepeticion() {
        Settings s = alertas();
        AlertEngine.Estado e = new AlertEngine.Estado();
        long t = NOW;
        eq(AlertEngine.UB, AlertEngine.evaluar(s, lect(50, 0, t), t, 0, e).sonar, "urgente baja suena");
        for (int m = 1; m < 5; m++) eq(-1, AlertEngine.evaluar(s, lect(50, 0, t + m * 60), t + m * 60, m, e).sonar, "minuto " + m + ": no repite");
        eq(AlertEngine.UB, AlertEngine.evaluar(s, lect(50, 0, t + 300), t + 300, 5, e).sonar, "repite a los 5 min");
        eq(AlertEngine.UB, AlertEngine.evaluar(s, lect(50, 0, t + 600), t + 600, 10, e).sonar, "y otra vez a los 10");
        AlertEngine.Estado e2 = new AlertEngine.Estado();
        AlertEngine.evaluar(s, lect(200, 0, t), t, 0, e2);
        eq(-1, AlertEngine.evaluar(s, lect(200, 0, t + 1740), t + 1740, 29, e2).sonar, "alta: no repite antes de 30 min");
        eq(AlertEngine.A, AlertEngine.evaluar(s, lect(200, 0, t + 1800), t + 1800, 30, e2).sonar, "alta: vuelve a avisar a los 30 min");
        s.alertRepeat[AlertEngine.A] = 60;
        eq(-1, AlertEngine.evaluar(s, lect(200, 0, t + 3500), t + 3500, 58, e2).sonar, "repetición configurable (60)");
        // un solo sonido cuando entran dos alertas a la vez
        AlertEngine.Estado e3 = new AlertEngine.Estado();
        AlertEngine.Decision d = AlertEngine.evaluar(s, lect(50, -2, t), t, 0, e3);
        eq(AlertEngine.UB, d.sonar, "urgente baja + caída: suena la urgente");
        check(d.activas[AlertEngine.CAIDA], "la caída queda activa");
        eq(-1, AlertEngine.evaluar(s, lect(50, -2, t + 60), t + 60, 1, e3).sonar, "al minuto siguiente no suena la caída aparte");
    }

    static void alertasSilencio() {
        Settings s = alertas();
        AlertEngine.Estado e = new AlertEngine.Estado();
        long t = NOW;
        AlertEngine.evaluar(s, lect(50, 0, t), t, 0, e);
        AlertEngine.silenciar(e, t + 30, 30);
        AlertEngine.Decision d = AlertEngine.evaluar(s, lect(50, 0, t + 300), t + 300, 5, e);
        eq(-1, d.sonar, "silenciada: no repite");
        check(d.silenciada && d.principal == AlertEngine.UB, "sigue visible como silenciada");
        eq(-1, AlertEngine.evaluar(s, lect(50, 0, t + 1800), t + 1800, 30, e).sonar, "aún silenciada a los 29,5 min");
        eq(AlertEngine.UB, AlertEngine.evaluar(s, lect(50, 0, t + 1860), t + 1860, 31, e).sonar, "termina la posposición: vuelve a sonar");
        // horario de silencio: nunca calla urgente baja
        s.alertQuiet = true; s.alertQuietFrom = "23:00"; s.alertQuietTo = "07:00";
        AlertEngine.Estado e2 = new AlertEngine.Estado();
        eq(-1, AlertEngine.evaluar(s, lect(200, 0, t), t, 23 * 60 + 30, e2).sonar, "23:30 alta: callada por el horario");
        eq(AlertEngine.UB, AlertEngine.evaluar(s, lect(50, 0, t + 60), t + 60, 2 * 60, e2).sonar, "02:00 urgente baja: suena igual");
        AlertEngine.Estado e3 = new AlertEngine.Estado();
        eq(AlertEngine.A, AlertEngine.evaluar(s, lect(200, 0, t), t, 8 * 60, e3).sonar, "08:00 fuera del horario: suena");
        check(AlertEngine.enHorario(6 * 60 + 59, "23:00", "07:00") && !AlertEngine.enHorario(7 * 60, "23:00", "07:00"), "límites del horario");
        check(AlertEngine.enHorario(13 * 60, "12:00", "14:00") && !AlertEngine.enHorario(14 * 60, "12:00", "14:00"), "horario de día");
        AlertEngine.reanudar(e);
        eq(0L, e.silenciadoHasta, "reanudar");
    }

    static void miniAuto250() {
        check(MiniPolicy.apagarAutoMini250(false, Boolean.TRUE, true), "teléfono con miniatura heredada y notificación: se apaga");
        check(!MiniPolicy.apagarAutoMini250(false, Boolean.TRUE, false), "sin notificación: se conserva (la miniatura es lo único que hay)");
        check(!MiniPolicy.apagarAutoMini250(true, Boolean.TRUE, true), "TV: nunca se toca");
        check(!MiniPolicy.apagarAutoMini250(false, null, true) && !MiniPolicy.apagarAutoMini250(false, Boolean.FALSE, true), "sin ajuste guardado o ya apagada: nada");
    }

    static void alertasEntendido() {
        Settings s = alertas();
        long t = NOW;
        // baja: «Entendido» calla hasta que termine el episodio
        AlertEngine.Estado e = new AlertEngine.Estado();
        eq(AlertEngine.B, AlertEngine.evaluar(s, lect(65, 0, t), t, 0, e).sonar, "baja suena");
        AlertEngine.entendido(e, t + 30);
        AlertEngine.Decision d = AlertEngine.evaluar(s, lect(65, 0, t + 3 * 3600), t + 3 * 3600, 180, e);
        eq(-1, d.sonar, "baja entendida: no repite ni a las 3 h");
        check(d.entendida && d.principal == AlertEngine.B && d.entendidaHasta == 0 && !d.silenciada, "sigue visible como entendida");
        eq(-1, AlertEngine.evaluar(s, lect(80, 0, t + 3 * 3600 + 60), t + 3 * 3600 + 60, 181, e).principal, "sale del episodio");
        eq(AlertEngine.B, AlertEngine.evaluar(s, lect(65, 0, t + 3 * 3600 + 120), t + 3 * 3600 + 120, 182, e).sonar, "episodio nuevo: suena otra vez");
        // urgente baja: vuelve a sonar a los 30 min si sigue
        AlertEngine.Estado e2 = new AlertEngine.Estado();
        AlertEngine.evaluar(s, lect(50, 0, t), t, 0, e2);
        AlertEngine.entendido(e2, t + 60);
        d = AlertEngine.evaluar(s, lect(50, 0, t + 600), t + 600, 10, e2);
        check(d.sonar == -1 && d.entendida && d.entendidaHasta == t + 60 + 1800, "urgente baja entendida: calla 30 min");
        eq(-1, AlertEngine.evaluar(s, lect(50, 0, t + 1800), t + 1800, 30, e2).sonar, "aún callada a los 29 min");
        d = AlertEngine.evaluar(s, lect(50, 0, t + 1860), t + 1860, 31, e2);
        check(d.sonar == AlertEngine.UB && !d.entendida, "a los 30 min sigue baja: vuelve a sonar");
        eq(AlertEngine.UB, AlertEngine.evaluar(s, lect(50, 0, t + 2160), t + 2160, 36, e2).sonar, "y repite cada 5 min");
        // de baja a urgente baja: lo entendido de la baja no calla la urgente
        AlertEngine.Estado e3 = new AlertEngine.Estado();
        AlertEngine.evaluar(s, lect(65, 0, t), t, 0, e3);
        AlertEngine.entendido(e3, t + 30);
        eq(AlertEngine.UB, AlertEngine.evaluar(s, lect(52, -1, t + 300), t + 300, 5, e3).sonar, "baja entendida y cae a urgente: suena");
        // reloj que retrocede: el «Entendido» se descarta (mejor sonar)
        AlertEngine.Estado e4 = new AlertEngine.Estado();
        AlertEngine.evaluar(s, lect(65, 0, t), t, 0, e4);
        AlertEngine.entendido(e4, t + 7200);
        check(!AlertEngine.evaluar(s, lect(65, 0, t + 60), t + 60, 1, e4).entendida, "entendido en el futuro se descarta");
        // persistencia
        KeyValue kv = new KeyValue.Memory();
        e2.guardar(kv);
        eq(t + 60, AlertEngine.Estado.cargar(kv).entendido[AlertEngine.UB], "entendido persistente");
    }

    static void alertasSinDatos() {
        Settings s = alertas();
        AlertEngine.Estado e = new AlertEngine.Estado();
        long t = NOW;
        AlertEngine.evaluar(s, lect(120, 0, t), t, 0, e);
        Reading vieja = lect(120, 0, t);
        eq(-1, AlertEngine.evaluar(s, vieja, t + 19 * 60, 19, e).principal, "19 min: todavía no");
        AlertEngine.Decision d = AlertEngine.evaluar(s, vieja, t + 20 * 60, 20, e);
        eq(AlertEngine.SIN, d.sonar, "20 min sin datos: suena");
        check(d.mensaje.contains("20 min"), "mensaje sin datos: " + d.mensaje);
        AlertEngine.Decision d2 = AlertEngine.evaluar(s, lect(50, 0, t), t + 21 * 60, 21, e);
        check(!d2.activas[AlertEngine.UB], "no alerta urgente baja con un valor viejo");
        eq(-1, AlertEngine.evaluar(s, lect(118, 0, t + 22 * 60), t + 22 * 60, 22, e).principal, "llega un dato: termina");
        // sin ninguna lectura desde el inicio
        AlertEngine.Estado e2 = new AlertEngine.Estado();
        AlertEngine.evaluar(s, null, t, 0, e2);
        eq(AlertEngine.SIN, AlertEngine.evaluar(s, null, t + 25 * 60, 25, e2).sonar, "sin ninguna lectura: suena tras el plazo");
        s.alertNoDataMin = 40;
        AlertEngine.Estado e3 = new AlertEngine.Estado();
        AlertEngine.evaluar(s, lect(120, 0, t), t, 0, e3);
        eq(-1, AlertEngine.evaluar(s, lect(120, 0, t), t + 30 * 60, 30, e3).principal, "plazo configurable (40)");
        // sin fuente configurada no suena, y el plazo empieza a contar al configurar
        Settings sc = alertas();
        sc.source = "";
        AlertEngine.Estado e4 = new AlertEngine.Estado();
        AlertEngine.evaluar(sc, null, t, 0, e4);
        eq(-1, AlertEngine.evaluar(sc, null, t + 60 * 60, 60, e4).principal, "sin configurar: no suena");
        sc.source = "llu";
        eq(-1, AlertEngine.evaluar(sc, null, t + 61 * 60, 61, e4).principal, "recién configurada: todavía no");
        eq(AlertEngine.SIN, AlertEngine.evaluar(sc, null, t + 81 * 60, 81, e4).sonar, "configurada hace 20 min sin datos: suena");
        // se borra la configuración y se vuelve a configurar: la lectura buena antigua no cuenta
        AlertEngine.Estado e5 = new AlertEngine.Estado();
        Settings sr = alertas();
        AlertEngine.evaluar(sr, lect(120, 0, t), t, 0, e5);
        sr.source = "";
        AlertEngine.evaluar(sr, null, t + 120 * 60, 120, e5);
        sr.source = "ns";
        eq(-1, AlertEngine.evaluar(sr, null, t + 121 * 60, 121, e5).principal, "reconfigurada: el plazo empieza de nuevo");
    }

    static void alertasCaida() {
        Settings s = alertas();
        AlertEngine.Estado e = new AlertEngine.Estado();
        long t = NOW;
        eq(-1, AlertEngine.evaluar(s, lect(130, -1, t), t, 0, e).sonar, "bajando lento: no es caída rápida");
        eq(AlertEngine.CAIDA, AlertEngine.evaluar(s, lect(125, -2, t + 60), t + 60, 1, e).sonar, "bajando: caída rápida");
        eq(AlertEngine.CAIDA, AlertEngine.evaluar(s, lect(118, -1, t + 120), t + 120, 2, e).principal, "sigue mientras baje");
        eq(-1, AlertEngine.evaluar(s, lect(116, 0, t + 180), t + 180, 3, e).principal, "estable: termina");
        AlertEngine.Estado e2 = new AlertEngine.Estado();
        eq(AlertEngine.CAIDA, AlertEngine.evaluar(s, lect(140, -3, t), t, 0, e2).sonar, "doble bajando (Nightscout)");
        AlertEngine.Estado e3 = new AlertEngine.Estado();
        eq(-1, AlertEngine.evaluar(s, lect(140, null, t), t, 0, e3).sonar, "tendencia desconocida: no");
    }

    static void alertasAjustes() throws Exception {
        Settings s = new Settings();
        check(s.alertOn[AlertEngine.UB] && s.alertOn[AlertEngine.SIN] && !s.alertOn[AlertEngine.B], "por defecto urgente baja y sin datos");
        check(Settings.load(new KeyValue.Memory()).alertOn[AlertEngine.SIN], "instalación nueva: sin datos encendida");
        KeyValue prev = new KeyValue.Memory();
        prev.put("source", "llu");               // guardó ajustes antes de que existieran las alertas
        Settings ps = Settings.load(prev);
        check(ps.alertOn[AlertEngine.UB] && !ps.alertOn[AlertEngine.SIN], "instalación previa sin la clave: no se enciende");
        KeyValue apag = new KeyValue.Memory();
        apag.put("alert.sindatos.on", "0");
        check(!Settings.load(apag).alertOn[AlertEngine.SIN], "apagada a mano: se respeta");
        eq(20, s.alertNoDataMin, "sin datos 20 min por defecto");
        eq(5, s.alertRepeat[AlertEngine.UB], "urgente baja repite cada 5 min");
        check(!s.alertScreenOff, "pantalla apagada desactivado por defecto");
        Settings m = s.merged(Json.obj(Json.parse("{\"alerts\":{\"b\":{\"on\":true,\"sound\":\"campana\",\"repeat\":45},\"ua\":{\"sound\":\"xx\"}},\"alertVolume\":150,\"alertQuiet\":true,\"alertQuietFrom\":\"22:30\",\"alertScreenOff\":true,\"alertNoDataMin\":3}")));
        check(m.alertOn[AlertEngine.B] && "campana".equals(m.alertSound[AlertEngine.B]) && m.alertRepeat[AlertEngine.B] == 45, "ajustes de una alerta");
        eq("insistente", m.alertSound[AlertEngine.UA], "sonido desconocido se ignora");
        eq(100, m.alertVolume, "volumen acotado");
        eq(10, m.alertNoDataMin, "sin datos mínimo 10 min");
        check(m.alertQuiet && "22:30".equals(m.alertQuietFrom) && m.alertScreenOff, "horario y pantalla apagada");
        KeyValue kv = new KeyValue.Memory();
        m.save(kv);
        Settings l = Settings.load(kv);
        check(l.alertOn[AlertEngine.B] && l.alertRepeat[AlertEngine.B] == 45 && l.alertScreenOff, "guardar/cargar alertas");
        Map<String, Object> pub = l.toPublicMap();
        check(Json.obj(Json.obj(pub, "alerts"), "b") != null, "contrato expone las alertas");
        // persistencia del estado
        AlertEngine.Estado e = new AlertEngine.Estado();
        AlertEngine.evaluar(alertas(), lect(50, 0, NOW), NOW, 0, e);
        AlertEngine.silenciar(e, NOW, 15);
        KeyValue ekv = new KeyValue.Memory();
        e.guardar(ekv);
        AlertEngine.Estado e2 = AlertEngine.Estado.cargar(ekv);
        check(e2.activa[AlertEngine.UB] && e2.silenciadoHasta == NOW + 900 && e2.ultimo[AlertEngine.UB] == NOW, "estado de alertas persistente");
    }

    static void sonidos() {
        String[] nombres = {"insistente", "suave", "campana", "caida", "aviso"};
        java.util.Set<Integer> largos = new java.util.HashSet<Integer>();
        for (String n : nombres) {
            short[] pcm = ToneSynth.generar(n, 80);
            int max = 0;
            for (short x : pcm) max = Math.max(max, Math.abs(x));
            check(pcm.length == ToneSynth.duracionMs(n) * ToneSynth.TASA / 1000 || Math.abs(pcm.length - ToneSynth.duracionMs(n) * ToneSynth.TASA / 1000) < 20, "duración de " + n);
            check(max > 15000 && max <= (int) (32767 * 0.85 * 0.8) + 2, n + ": amplitud según volumen (" + max + ")");
            check(Math.abs(pcm[0]) < 200 && Math.abs(pcm[pcm.length - 1]) < 1000, n + ": empieza y termina sin chasquido");
            largos.add(pcm.length);
        }
        check(largos.size() >= 4, "patrones distintos por tipo");
        short[] medio = ToneSynth.generar("insistente", 40);
        int mm = 0;
        for (short x : medio) mm = Math.max(mm, Math.abs(x));
        check(mm > 7000 && mm < 10500, "volumen 40 = mitad de amplitud (" + mm + ")");
        short[] mudo = ToneSynth.generar("insistente", 0);
        int m = 0;
        for (short x : mudo) m = Math.max(m, Math.abs(x));
        eq(0, m, "volumen 0 = silencio");
        check(ToneSynth.duracionMs("insistente") >= 2000, "urgente: insistente (≥ 2 s)");
    }

    // ------------------------------------------------------------------
    // Regresión de la revisión de seguridad
    // ------------------------------------------------------------------
    static Transport fijo(final int code, final String body) {
        return new Transport() {
            public Response send(String m, String u, Map<String, String> h, String b) { return new Response(code, body); }
        };
    }

    static Settings nsCfg(String url, String token) {
        Settings s = new Settings();
        s.source = "ns"; s.nsUrl = url; s.nsToken = token;
        return s;
    }

    /** H-04: sgv "NaN" (texto) ya no se muestra como 0 mg/dL vigente. */
    static void regH04NaN() throws Exception {
        String body = "[{\"sgv\":\"NaN\",\"date\":" + (NOW * 1000) + ",\"direction\":\"Flat\"}]";
        Reading r = new DataClient(fijo(200, body), new KeyValue.Memory(), new FakeClock()).read(nsCfg("https://ns.ejemplo.cl", ""), true);
        check(!r.ok, "NaN: no es una lectura válida");
        eq(null, r.mgdl, "NaN: sin valor");
        check(!r.isFresh(NOW, 5), "NaN: nunca vigente");
        Map<String, Object> m = r.toMap(NOW, 5);
        eq(null, m.get("mgdl"), "NaN: el contrato no lleva 0");
        eq(Boolean.TRUE, m.get("stale"), "NaN: viejo");
        for (String v : new String[]{"\"Infinity\"", "\"1e999\"", "\"0x1p6\"", "-5", "0", "701"}) {
            String b = "[{\"sgv\":" + v + ",\"date\":" + (NOW * 1000) + "}]";
            Reading x = new DataClient(fijo(200, b), new KeyValue.Memory(), new FakeClock()).read(nsCfg("https://ns.ejemplo.cl", ""), true);
            check(!x.ok && x.mgdl == null, "sgv " + v + " rechazado");
        }
        Reading z = new Reading();                         // aunque algo dejara un 0, toMap no lo publica como vigente
        z.ok = true; z.mgdl = 0; z.time = NOW;
        check(!z.isFresh(NOW, 5), "0 mg/dL nunca vigente");
        eq(null, z.toMap(NOW, 5).get("mgdl"), "0 mg/dL no llega a la interfaz");
        eq(Boolean.FALSE, z.toMap(NOW, 5).get("ok"), "0 mg/dL: ok=false");
        eq(null, Reading.mgdlFrom(Json.obj(Json.parse("{\"ValueInMgPerDl\":\"NaN\",\"Value\":\"NaN\"}"))), "LLU NaN");
    }

    /** H-05: JSON anidado hostil no lanza StackOverflowError (prueba con pila de 1 MiB como Android). */
    static void regH05Anidado() throws Exception {
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 200000; i++) deep.append('[');
        final String d = deep.toString();
        final Object[] res = new Object[1];
        Thread t = new Thread(null, new Runnable() {
            public void run() {
                try { res[0] = new DataClient(fijo(200, d), new KeyValue.Memory(), new FakeClock()).read(nsCfg("https://ns.ejemplo.cl", ""), true); }
                catch (Throwable e) { res[0] = e; }
            }
        }, "gv-lectura", 1024 * 1024);
        t.start(); t.join();
        check(res[0] instanceof Reading, "200 000 '[' -> lectura fallida, no excepción (" + res[0] + ")");
        check(res[0] instanceof Reading && !((Reading) res[0]).ok, "respuesta anidada = error controlado");
        StringBuilder ok = new StringBuilder(), mal = new StringBuilder();
        for (int i = 0; i < Json.MAX_DEPTH; i++) ok.append('[');
        for (int i = 0; i < Json.MAX_DEPTH; i++) ok.append(']');
        for (int i = 0; i <= Json.MAX_DEPTH; i++) mal.append('{').append("\"a\":");
        mal.append('1');
        for (int i = 0; i <= Json.MAX_DEPTH; i++) mal.append('}');
        check(Json.tryParse(ok.toString()) != null, "64 niveles: válido");
        check(Json.tryParse(mal.toString()) == null, "65 niveles: rechazado");
        check(Json.tryParse(d) == null, "tryParse nunca lanza");
    }

    /** H-10: una entrada futura o sin fecha no tapa la lectura real más nueva. */
    static void regH10Futuro() throws Exception {
        String body = "[{\"sgv\":110,\"date\":" + ((NOW + 86400) * 1000) + "},{\"sgv\":123,\"date\":" + ((NOW - 60) * 1000) + "}]";
        Reading r = new DataClient(fijo(200, body), new KeyValue.Memory(), new FakeClock()).read(nsCfg("https://ns.ejemplo.cl", ""), true);
        eq(123, r.mgdl, "gana la lectura real de hace 1 min");
        check(r.isFresh(NOW, 5), "y está vigente");
        for (long[] p : r.history) check(p[0] <= NOW + Reading.FUTURO_MAX_S, "sin puntos del futuro en el historial");
        String b2 = "[{\"sgv\":120},{\"sgv\":130,\"date\":" + (NOW * 1000) + "}]";
        Reading r2 = new DataClient(fijo(200, b2), new KeyValue.Memory(), new FakeClock()).read(nsCfg("https://ns.ejemplo.cl", ""), true);
        eq(130, r2.mgdl, "primera sin fecha no bloquea");
        eq(NOW, r2.time, "hora de la lectura real");
        String b3 = "[{\"sgv\":140,\"date\":" + ((NOW + 3600) * 1000) + "}]";
        Reading r3 = new DataClient(fijo(200, b3), new KeyValue.Memory(), new FakeClock()).read(nsCfg("https://ns.ejemplo.cl", ""), true);
        check(!r3.isFresh(NOW, 5), "solo futura: se muestra como vieja");
    }

    /** I-05: Json.num y el parser siguen la gramática numérica de JSON. */
    static void regI05Numeros() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("x", "0x1p6"); m.put("y", "Infinity"); m.put("z", "NaN"); m.put("w", " 12 "); m.put("v", "5.4"); m.put("u", "1e999");
        eq(null, Json.num(m, "x"), "hexadecimal");
        eq(null, Json.num(m, "y"), "Infinity");
        eq(null, Json.num(m, "z"), "NaN");
        eq(12.0, Json.num(m, "w"), "entero en texto");
        eq(5.4, Json.num(m, "v"), "decimal en texto");
        eq(null, Json.num(m, "u"), "desborde");
        for (String bad : new String[]{"+1", "01", "1.", ".5", "1e", "--1", "1e999", "NaN", "Infinity"}) {
            check(Json.tryParse(bad) == null, "JSON inválido: " + bad);
        }
        eq(-0.5, Json.parse("-0.5"), "negativo decimal");
        eq(1200.0, Json.parse("1.2E3"), "exponente");
    }

    /** H-18: los colores personalizados se guardan en forma canónica (Java y JS leen lo mismo). */
    static void regH18Colores() throws Exception {
        Settings s = new Settings();
        Settings m = s.merged(Json.obj(Json.parse("{\"customColors\":\" #ff4d6a, #FF9F45,#3ddc97 ,#FFD84D,#C48BFF \"}")));
        eq("#FF4D6A,#FF9F45,#3DDC97,#FFD84D,#C48BFF", m.customColors, "forma canónica");
        KeyValue kv = new KeyValue.Memory();
        kv.put("customColors", "#ff4d6a, #FF9F45,#3DDC97,#FFD84D,#C48BFF");
        eq("#FF4D6A,#FF9F45,#3DDC97,#FFD84D,#C48BFF", Settings.load(kv).customColors, "normaliza al cargar");
        kv.put("customColors", "#FF4D6A,\"><img>,#3DDC97,#FFD84D,#C48BFF");
        eq(Settings.DEFAULT_CUSTOM, Settings.load(kv).customColors, "valor dañado: vuelve al predeterminado");
        boolean err = false;
        try { s.merged(Json.obj(Json.parse("{\"customColors\":\"#FF4D6A,#FF9F45,red,#FFD84D,#C48BFF\"}"))); } catch (GlucoException e) { err = true; }
        check(err, "color no hexadecimal rechazado");
    }

    /** H-12 (+H-11): un secreto guardado no viaja a un destino nuevo; cambiar de fuente lo borra. */
    static void regH12Destino() throws Exception {
        Settings s = nsCfg("https://ns.ejemplo.cl", "tok-secreto");
        Settings m = s.merged(Json.obj(Json.parse("{\"source\":\"ns\",\"nsUrl\":\"https://atacante.tld\"}")));
        eq("", m.nsToken, "URL nueva sin token: se borra el token");
        FakeHttp h = new FakeHttp().on("https://atacante.tld/api/v1/entries/sgv.json", 200, "[]");
        new DataClient(h, new KeyValue.Memory(), new FakeClock()).test(m);
        check(!h.calls.get(0).url.contains("tok-secreto"), "testConfig no envía el token guardado al host nuevo");
        m = s.merged(Json.obj(Json.parse("{\"nsUrl\":\"NS.ejemplo.cl/\",\"nsToken\":\"" + Settings.MASK + "\"}")));
        eq("tok-secreto", m.nsToken, "misma URL en otra forma: se conserva");
        m = s.merged(Json.obj(Json.parse("{\"nsUrl\":\"https://otro.cl\",\"nsToken\":\"nuevo\"}")));
        eq("nuevo", m.nsToken, "URL nueva con token nuevo");
        Settings l = llu();
        m = l.merged(Json.obj(Json.parse("{\"lluEmail\":\"otra@ejemplo.cl\",\"lluPassword\":\"" + Settings.MASK + "\"}")));
        eq("", m.lluPassword, "correo nuevo sin contraseña: se borra");
        check(m.missingForSource() != null, "y se pide de nuevo");
        m = l.merged(Json.obj(Json.parse("{\"lluRegion\":\"eu\"}")));
        eq("", m.lluPassword, "región nueva sin contraseña: se borra");
        m = l.merged(Json.obj(Json.parse("{\"lluEmail\":\"SEGUIDOR@ejemplo.cl\"}")));
        eq("secreta", m.lluPassword, "mismo correo (mayúsculas): se conserva");
        m = l.merged(Json.obj(Json.parse("{\"lluRegion\":\"eu\",\"lluPassword\":\"otra\"}")));
        eq("otra", m.lluPassword, "región nueva con contraseña nueva");
        Settings ambos = llu(); ambos.nsUrl = "https://ns.ejemplo.cl"; ambos.nsToken = "t";
        m = ambos.merged(Json.obj(Json.parse("{\"source\":\"ns\"}")));
        eq("", m.lluPassword, "cambiar de fuente borra la contraseña de LibreLinkUp");
        eq("", m.nsToken, "y el token anterior si no se vuelve a escribir");
        m = ambos.merged(Json.obj(Json.parse("{\"source\":\"demo\"}")));
        check(m.lluPassword.isEmpty() && m.nsToken.isEmpty(), "a DEMO: sin secretos guardados");
    }

    /** H-11: la huella de la sesión usa HMAC con sal aleatoria por equipo (no SHA-256 simple). */
    static void regH11Owner() throws Exception {
        KeyValue a = new KeyValue.Memory(), b = new KeyValue.Memory();
        String oa = new LibreLinkUp(fijo(500, ""), a).owner(llu());
        String ob = new LibreLinkUp(fijo(500, ""), b).owner(llu());
        Settings c = llu();
        check(!oa.equals(Hash.sha256Hex(c.lluEmail.toLowerCase() + "\n" + c.lluPassword + "\n" + c.lluRegion)), "no es SHA-256 sin sal");
        check(!oa.equals(ob), "sal distinta por equipo");
        eq(32, a.get("llu.sal", "").length(), "sal de 16 bytes");
        eq(oa, new LibreLinkUp(fijo(500, ""), a).owner(llu()), "estable en el mismo equipo");
        eq("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8", Hash.hmacSha256Hex("key", "The quick brown fox jumps over the lazy dog"), "HMAC-SHA256 (vector conocido)");
    }

    /** H-17: Timestamp (hora local) solo como respaldo, nunca en el futuro, y coherente con FactoryTimestamp. */
    static void regH17Sellos() {
        TimeZone cl = TimeZone.getTimeZone("America/Santiago");
        Map<String, Object> m = Json.obj(Json.parse("{\"FactoryTimestamp\":\"11/19/2026 11:05:00 PM\",\"Timestamp\":\"11/19/2026 8:05:00 PM\"}"));
        eq(1795129500L, LibreLinkUp.timeOf(m, cl, NOW), "coherentes (UTC-3)");
        m = Json.obj(Json.parse("{\"FactoryTimestamp\":\"11/19/2026 11:05:00 PM\",\"Timestamp\":\"11/19/2026 8:12:00 PM\"}"));
        eq(null, LibreLinkUp.timeOf(m, cl, NOW), "desfase de 3 h 7 min: incoherentes");
        m = Json.obj(Json.parse("{\"FactoryTimestamp\":\"11/19/2026 11:05:00 PM\",\"Timestamp\":\"11/18/2026 1:05:00 AM\"}"));
        eq(null, LibreLinkUp.timeOf(m, cl, NOW), "desfase de 22 h: incoherentes");
        m = Json.obj(Json.parse("{\"FactoryTimestamp\":\"basura\",\"Timestamp\":\"11/19/2026 8:05:00 PM\"}"));
        eq(null, LibreLinkUp.timeOf(m, cl, NOW), "FactoryTimestamp ilegible: no se usa el respaldo");
        m = Json.obj(Json.parse("{\"Timestamp\":\"11/19/2026 8:05:00 PM\"}"));
        eq(1795129500L, LibreLinkUp.timeOf(m, cl, NOW), "solo Timestamp, en el pasado");
        m = Json.obj(Json.parse("{\"Timestamp\":\"11/19/2026 8:30:00 PM\"}"));
        eq(null, LibreLinkUp.timeOf(m, cl, NOW), "solo Timestamp en el futuro: descartado (tolerancia 0)");
        m = Json.obj(Json.parse("{\"Timestamp\":\"11/19/2026 11:05:00 PM\"}"));
        eq(null, LibreLinkUp.timeOf(m, cl, NOW), "otra zona (dato del paciente en UTC): futuro, descartado");
    }

    /** H-14: el token no viaja por http:// fuera de la red local. */
    static void regH14Http() throws Exception {
        for (String h : new String[]{"192.168.1.5", "10.0.0.2", "172.20.1.1", "127.0.0.1", "169.254.3.4", "nightscout.local", "raspberrypi", "localhost", "fd00::1", "fe80::1", "::1"}) {
            check(RedSegura.esLocal(h), "local: " + h);
        }
        for (String h : new String[]{"8.8.8.8", "172.32.0.1", "192.169.1.1", "ns.ejemplo.cl", "local.ejemplo.cl", "2001:db8::1", "999.1.1.1", ""}) {
            check(!RedSegura.esLocal(h), "pública: " + h);
        }
        boolean err = false;
        try { Nightscout.buildUrl("http://ns.ejemplo.cl", "tok", 5); } catch (GlucoException e) { err = e.getMessage().equals(Nightscout.MSG_HTTP_TOKEN); }
        check(err, "http público + token: rechazado con mensaje claro");
        check(Nightscout.buildUrl("http://192.168.1.5:1337", "tok", 5).contains("token=tok"), "http local + token: permitido");
        check(Nightscout.buildUrl("http://[fd00::5]:1337", "tok", 5).contains("token=tok"), "http IPv6 local + token");
        check(Nightscout.buildUrl("http://ns.ejemplo.cl", "", 5).startsWith("http://"), "http público sin token: permitido");
        err = false;
        try { new HttpTransport().send("GET", "http://ns.ejemplo.cl/api?token=x", null, null); } catch (IOException e) { err = e.getMessage().contains("red local"); }
        check(err, "HttpTransport bloquea el token por http público antes de conectar");
        check(RedSegura.httpPublico("http://ns.ejemplo.cl") && !RedSegura.httpPublico("https://ns.ejemplo.cl"), "httpPublico");
    }

    /** H-13: en Android 5–7.0 solo se copian las raíces del sistema, nunca las CA de usuario. */
    static void regH13Raices() {
        check(RedSegura.aliasDeSistema("system:4e2a1b3c.0"), "raíz del sistema");
        check(!RedSegura.aliasDeSistema("user:7f3e2d1a.0"), "CA de usuario excluida");
        check(!RedSegura.aliasDeSistema(null), "alias nulo");
    }

    /** Servidor local que responde a goteo (como drip_server.py de la PoC). */
    static java.net.ServerSocket goteo(final int bytesCuerpo, final int pausaMs) throws IOException {
        final java.net.ServerSocket ss = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    java.net.Socket c = ss.accept();
                    c.getInputStream().read(new byte[4096]);
                    java.io.OutputStream o = c.getOutputStream();
                    o.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + bytesCuerpo + "\r\n\r\n").getBytes("UTF-8"));
                    o.flush();
                    byte[] buf = new byte[pausaMs == 0 ? 65536 : 1];
                    java.util.Arrays.fill(buf, (byte) ' ');
                    for (int n = 0; n < bytesCuerpo; n += buf.length) {
                        o.write(buf, 0, Math.min(buf.length, bytesCuerpo - n)); o.flush();
                        if (pausaMs > 0) Thread.sleep(pausaMs);
                    }
                    c.close();
                } catch (Exception ignored) { /* el cliente cortó */ }
            }
        }, "goteo");
        t.setDaemon(true);
        t.start();
        return ss;
    }

    /** H-06: plazo total por petición aunque el servidor nunca supere el plazo de lectura. */
    static void regH06Goteo() throws Exception {
        java.net.ServerSocket ss = goteo(100000, 300);
        long t0 = System.currentTimeMillis();
        boolean corte = false;
        try { new HttpTransport().send("GET", "http://127.0.0.1:" + ss.getLocalPort() + "/api/v1/entries/sgv.json", null, null, 2000); }
        catch (java.net.SocketTimeoutException e) { corte = true; }
        long dur = System.currentTimeMillis() - t0;
        ss.close();
        check(corte, "goteo: SocketTimeoutException por plazo total");
        check(dur >= 1800 && dur < 5000, "goteo cortado a los ~2 s (" + dur + " ms)");
        check(HttpTransport.TOTAL_MS <= 25000 && DataClient.PLAZO_CONSULTA_MS <= 25000, "plazos de 25 s");
    }

    /** H-05: respuesta mayor que MAX_BODY se corta (evita OOM en equipos con poca memoria). */
    static void regH05Cuerpo() throws Exception {
        java.net.ServerSocket ss = goteo(600 * 1024, 0);
        boolean err = false;
        try { new HttpTransport().send("GET", "http://127.0.0.1:" + ss.getLocalPort() + "/x", null, null, 10000); }
        catch (IOException e) { err = e.getMessage() != null && e.getMessage().contains("grande"); }
        ss.close();
        check(err, "600 KB: respuesta demasiado grande");
    }

    /** Alertas: una lectura inválida, futura o vieja nunca dispara alertas de rango (sí «sin datos»). */
    static void regAlertasInvalidas() {
        Settings s = alertas();
        long t = NOW;
        AlertEngine.Estado e = new AlertEngine.Estado();
        AlertEngine.evaluar(s, lect(120, 0, t), t, 0, e);
        AlertEngine.Decision d = AlertEngine.evaluar(s, lect(0, -3, t + 60), t + 60, 1, e);
        check(!d.activas[AlertEngine.UB] && !d.activas[AlertEngine.CAIDA], "0 mg/dL (NaN de la PoC) no dispara urgente baja");
        Reading fut = lect(40, 0, t + 3 * 3600);
        d = AlertEngine.evaluar(s, fut, t + 120, 2, e);
        check(!d.activas[AlertEngine.UB], "lectura del futuro no dispara alertas de valor");
        d = AlertEngine.evaluar(s, lect(800, 0, t + 180), t + 180, 3, e);
        check(!d.activas[AlertEngine.UA], "800 mg/dL fuera de rango físico: no es lectura");
        d = AlertEngine.evaluar(s, lect(0, 0, t + 20 * 60), t + 20 * 60, 20, e);
        eq(AlertEngine.SIN, d.sonar, "solo lecturas inválidas: suena «sin datos» a los 20 min");
        // una lectura con +5 min de desfase (dentro de la tolerancia) no retrasa «sin datos»
        AlertEngine.Estado e2 = new AlertEngine.Estado();
        AlertEngine.evaluar(s, lect(120, 0, t + 300), t, 0, e2);
        check(e2.ultimaFresca <= t, "hora de referencia acotada a ahora");
        // reloj que retrocede: el estado guardado no bloquea las repeticiones
        AlertEngine.Estado e3 = new AlertEngine.Estado();
        AlertEngine.evaluar(s, lect(50, 0, t), t, 0, e3);
        e3.ultimo[AlertEngine.UB] = t + 86400;
        e3.silenciadoHasta = t + 30 * 86400L;
        d = AlertEngine.evaluar(s, lect(50, 0, t + 60), t + 60, 1, e3);
        eq(AlertEngine.UB, d.sonar, "reloj atrasado/estado absurdo: la urgente baja vuelve a sonar");
    }

    // ------------------------------------------------------------------
    // Ventana flotante (2.3.1)
    // ------------------------------------------------------------------
    static String argb(int c) { return String.format("#%08X", c); }
    static String rgb(int c) { return String.format("#%06X", c & 0xFFFFFF); }

    /** Los colores de VentanaFlotante.java son exactamente los de logica.js (vista previa). */
    static void ventanaColoresWeb() throws Exception {
        List<Object> casos = Json.arr(Json.obj(Json.parse(fx("tonos.json"))), "ventana");
        check(casos != null && casos.size() >= 380, "casos de la ventana flotante en el archivo de control");
        for (Object o : casos) {
            Map<String, Object> c = Json.obj(o);
            Settings s = new Settings();
            s.palette = Json.str(c, "paleta");
            s.customColors = "#808080,#110000,#FFFFEE,#00FF00,#0000FF";
            s.highContrast = Json.bool(c, "ac");
            s.floatOpacity = Json.num(c, "opacidad").intValue();
            int st = Json.num(c, "estado").intValue();
            VentanaFlotante.Colores k = VentanaFlotante.colores(st, s, Json.bool(c, "oscuro"), Json.bool(c, "alerta"));
            String q = s.palette + (Json.bool(c, "oscuro") ? " oscuro" : " claro") + (s.highContrast ? " AC" : "") + " " + s.floatOpacity + "% estado " + st;
            eq(Json.str(c, "fondo"), argb(k.fondo), "fondo " + q);
            eq(Json.str(c, "borde"), argb(k.borde), "borde " + q);
            eq(Json.str(c, "valor"), rgb(k.valor), "valor " + q);
            eq(Json.str(c, "texto"), rgb(k.texto), "texto " + q);
            eq(Json.str(c, "texto2"), rgb(k.texto2), "texto2 " + q);
            eq(Json.str(c, "acento"), rgb(k.acento), "acento " + q);
            eq(Json.str(c, "sombra"), rgb(k.sombra), "sombra " + q);
            eq(Json.num(c, "bordeDp"), (double) k.bordeDp, "grosor del borde " + q);
        }
    }

    /**
     * Contraste en el peor caso (vidrio translúcido sobre blanco y sobre negro), todas las paletas,
     * modos, estados y alto contraste:
     *  - con la opacidad por defecto (72 %): textos ≥ 4,5:1 y número ≥ 3:1 (texto grande, AA);
     *  - contra el vidrio opaco (lo que deja la sombra bajo cada letra, con cualquier opacidad):
     *    textos ≥ 7:1 y número ≥ 4,5:1 (gris del dato viejo ≥ 3:1);
     *  - alto contraste: fondo opaco y todo ≥ 7:1.
     */
    static void ventanaContraste() {
        String[] paletas = {"estandar", "daltonismo", "pastel", "personalizada"};
        int combos = 0;
        double minNum = 99, minTxt = 99;
        for (String p : paletas) for (int osc = 0; osc < 2; osc++) for (int ac = 0; ac < 2; ac++) for (int st = 0; st <= Ranges.STALE; st++) {
            Settings s = new Settings();
            s.palette = p; s.highContrast = ac == 1;
            s.customColors = "#808080,#110000,#FFFFEE,#00FF00,#0000FF";
            boolean viejo = st == Ranges.STALE;
            String q = p + (osc == 1 ? " oscuro" : " claro") + (ac == 1 ? " AC" : "") + " estado " + st;
            VentanaFlotante.Colores k = VentanaFlotante.colores(st, s, osc == 1, false);
            if (ac == 1) {
                check((k.fondo >>> 24) == 0xFF, "alto contraste: fondo opaco " + q);
                check(k.bordeDp >= 3, "alto contraste: borde grueso " + q);
                for (int c : new int[]{k.valor, k.texto, k.texto2}) check(Tonal.contrast(c, k.fondo) >= 7.0, "alto contraste ≥ 7 " + q);
            } else {
                check(VentanaFlotante.contrastePeor(k.texto, k.fondo) >= 4.5, "texto del rango ≥ 4,5 con 72 % " + q);
                check(VentanaFlotante.contrastePeor(k.texto2, k.fondo) >= 4.5, "antigüedad ≥ 4,5 con 72 % " + q);
                double cn = VentanaFlotante.contrastePeor(k.valor, k.fondo);
                check(cn >= 3.0, "número ≥ 3 con 72 % " + q + ": " + cn);
                minNum = Math.min(minNum, cn);
                minTxt = Math.min(minTxt, Math.min(VentanaFlotante.contrastePeor(k.texto, k.fondo), VentanaFlotante.contrastePeor(k.texto2, k.fondo)));
                for (int op : new int[]{40, 55, 100}) {
                    s.floatOpacity = op;
                    VentanaFlotante.Colores k2 = VentanaFlotante.colores(st, s, osc == 1, false);
                    check(Tonal.contrast(k2.texto, k2.sombra) >= 7 && Tonal.contrast(k2.texto2, k2.sombra) >= 7, "textos ≥ 7 sobre la sombra " + op + "% " + q);
                    check(Tonal.contrast(k2.valor, k2.sombra) >= (viejo ? 3.0 : 4.5), "número sobre la sombra " + op + "% " + q);
                    check((k2.fondo >>> 24) == Math.round(op * 255f / 100f), "opacidad " + op + "% " + q);
                }
                check((k.borde >>> 24) == 0x80, "borde a media opacidad " + q);
                check((VentanaFlotante.colores(st, s, osc == 1, true).borde >>> 24) == 0xFF, "con alerta: borde sólido " + q);
            }
            combos++;
        }
        eq(96, combos, "combinaciones (4 paletas × 2 modos × 2 contrastes × 6 estados)");
        System.out.println(String.format("      ventana flotante, peor caso con 72 %%: número %.2f:1, textos %.2f:1", minNum, minTxt));
    }

    /** Tamaño, posición y márgenes por equipo. */
    static void ventanaPosicion() {
        // Mediano: alrededor de la mitad del área de la tarjeta anterior (200 × 92 dp)
        float numW = 38f * 0.5f * 3, cif = 38f * 0.71f, col = 62f;   // "112" condensado y columna típica
        float w = VentanaFlotante.ancho(numW, true, cif, col);
        float area = w * VentanaFlotante.ALTO;
        check(area <= 200f * 92f * 0.62f && area >= 200f * 92f * 0.35f, "mediano ≈ mitad del área anterior: " + Math.round(w) + "×" + (int) VentanaFlotante.ALTO + " dp");
        check(VentanaFlotante.ancho(numW, false, cif, col) < w, "sin flecha la tarjeta se achica (sin hueco)");
        eq(0.8f, VentanaFlotante.escala("pequeno"), "escala pequeño");
        eq(1.0f, VentanaFlotante.escala("mediano"), "escala mediano");
        eq(1.3f, VentanaFlotante.escala("grande"), "escala grande");
        eq(1.0f, VentanaFlotante.escala("otro"), "tamaño desconocido = mediano");
        // TV 1920×1080 (densidad 2): zona segura 3,5 % / 4 %
        int[] m = VentanaFlotante.margenes(1920, 1080, 2f, true, "ar-der");
        eq(67, m[0], "TV: margen horizontal 3,5 %");
        eq(43, m[1], "TV: margen vertical 4 %");
        m = VentanaFlotante.margenes(3840, 2160, 3f, true, "ab-izq");
        eq(134, m[0], "TV 4K: margen horizontal");
        eq(86, m[1], "TV 4K abajo: mismo margen vertical");
        // Teléfono 1080×2400 (densidad 2,625)
        m = VentanaFlotante.margenes(1080, 2400, 2.625f, false, "ar-der");
        eq(32, m[0], "teléfono: 3 % del ancho");
        eq(96, m[1], "teléfono arriba: 4 % (deja ver la barra de estado)");
        m = VentanaFlotante.margenes(1080, 2400, 2.625f, false, "ab-izq");
        eq(144, m[1], "teléfono abajo: 6 % (barra de navegación)");
        m = VentanaFlotante.margenes(480, 480, 1f, false, "ar-der");
        eq(24, m[1], "teléfono chico: mínimo 24 dp arriba");
        check(VentanaFlotante.izquierda("ab-izq") && !VentanaFlotante.izquierda("ar-der"), "lado");
        check(VentanaFlotante.abajo("ab-der") && !VentanaFlotante.abajo("ar-izq"), "arriba/abajo");
        // Textos de la columna
        Reading r = lect(112, 0, NOW - 180);
        String[] ln = VentanaFlotante.lineas(r, Ranges.IN_RANGE, NOW);
        eq("En rango", ln[0], "línea del rango");
        eq("hace 3 min", ln[1], "línea de la antigüedad");
        ln = VentanaFlotante.lineas(lect(112, 0, NOW - 25 * 60), Ranges.STALE, NOW);
        eq("Sin datos", ln[0], "sin datos: primera línea");
        eq("hace 25 min", ln[1], "sin datos: antigüedad");
        ln = VentanaFlotante.lineas(null, Ranges.STALE, NOW);
        eq("Sin datos", ln[0], "sin lectura");
    }

    /** Ajustes de la ventana flotante: valores por defecto, listas blancas y límites. */
    static void ventanaAjustes() throws Exception {
        Settings s = new Settings();
        eq("mediano", s.floatSize, "tamaño por defecto");
        eq(72, s.floatOpacity, "opacidad por defecto");
        eq("ar-izq", s.floatPos, "posición por defecto: arriba a la izquierda (2.4.0)");
        Settings m = s.merged(Json.obj(Json.parse("{\"floatSize\":\"grande\",\"floatOpacity\":15,\"floatPos\":\"ab-izq\"}")));
        eq("grande", m.floatSize, "tamaño grande");
        eq(40, m.floatOpacity, "opacidad mínima 40");
        eq("ab-izq", m.floatPos, "abajo a la izquierda");
        m = s.merged(Json.obj(Json.parse("{\"floatSize\":\"<b>\",\"floatOpacity\":250,\"floatPos\":\"centro\"}")));
        eq("mediano", m.floatSize, "tamaño inválido ignorado");
        eq(100, m.floatOpacity, "opacidad máxima 100");
        eq("ar-izq", m.floatPos, "posición inválida ignorada");
        KeyValue kv = new KeyValue.Memory();
        s.merged(Json.obj(Json.parse("{\"floatSize\":\"pequeno\",\"floatOpacity\":55,\"floatPos\":\"ab-der\"}"))).save(kv);
        Settings l = Settings.load(kv);
        check("pequeno".equals(l.floatSize) && l.floatOpacity == 55 && "ab-der".equals(l.floatPos), "guardar/cargar");
        kv.put("floatOpacity", "9999");
        eq(100, Settings.load(kv).floatOpacity, "valor guardado fuera de rango se acota");
        Map<String, Object> pub = l.toPublicMap();
        check("pequeno".equals(pub.get("floatSize")) && Integer.valueOf(55).equals(pub.get("floatOpacity")), "interfaz recibe los ajustes");
    }

    // ------------------------------------------------------------------
    // 2.3.2: miniatura automática al salir y notificación por defecto
    // ------------------------------------------------------------------
    static void salidaMiniatura() {
        String N = MiniPolicy.SALIR_NADA, P = MiniPolicy.SALIR_PIP, PA = MiniPolicy.SALIR_PIP_AUTO, V = MiniPolicy.SALIR_VENTANA;
        // valores de fábrica
        check(MiniPolicy.autoMini(null, true), "TV: activada por defecto");
        check(!MiniPolicy.autoMini(null, false), "teléfono: desactivada por defecto");
        check(MiniPolicy.autoMini(true, false) && !MiniPolicy.autoMini(false, true), "lo guardado manda");
        // equipo × ajuste × API × función PiP × permiso
        eq(N, MiniPolicy.alSalir(false, 34, true, true, false, true, false), "teléfono 14 con PiP, ajuste apagado: nada");
        eq(PA, MiniPolicy.alSalir(false, 34, true, true, true, true, false), "teléfono 14 con PiP, ajuste encendido: PiP automático");
        eq(P, MiniPolicy.alSalir(false, 28, true, true, true, true, false), "teléfono 9 con PiP: pedir PiP");
        eq(V, MiniPolicy.alSalir(false, 24, false, true, true, true, false), "teléfono 7 sin PiP con permiso: ventana");
        eq(N, MiniPolicy.alSalir(false, 24, false, false, true, true, false), "sin PiP y sin permiso: nada");
        eq(N, MiniPolicy.alSalir(false, 21, false, true, false, true, false), "Android 5, ajuste apagado: nada");
        eq(V, MiniPolicy.alSalir(true, 30, true, true, true, true, false), "TV 11 (declara PiP): ventana flotante");
        eq(PA, MiniPolicy.alSalir(true, 34, true, true, true, true, false), "TV 14 con PiP: PiP automático");
        eq(N, MiniPolicy.alSalir(true, 30, true, true, false, true, false), "TV con el ajuste apagado: nada");
        eq(N, MiniPolicy.alSalir(true, 30, true, true, true, false, false), "sin configurar: nada");
        eq(N, MiniPolicy.alSalir(true, 34, true, true, true, true, true), "saliendo con «Salir»: nada");
        // setAutoEnterEnabled (Android 12+)
        check(MiniPolicy.autoEnterPip(false, 31, true, true, true, false), "API 31 con ajuste: auto PiP");
        check(!MiniPolicy.autoEnterPip(false, 31, true, false, true, false), "API 31 sin ajuste: setAutoEnterEnabled(false)");
        check(!MiniPolicy.autoEnterPip(false, 30, true, true, true, false), "API 30: no aplica");
        check(!MiniPolicy.autoEnterPip(true, 33, true, true, true, false), "TV 13: no usa PiP");
        // Atrás en la pantalla principal
        eq("mini", MiniPolicy.atras(true, true), "Atrás con el ajuste: miniatura");
        eq("sistema", MiniPolicy.atras(false, true), "Atrás sin el ajuste: Android normal");
        eq("sistema", MiniPolicy.atras(true, false), "Atrás sin configurar: Android normal");
    }

    static void notifPorDefecto() {
        check(MiniPolicy.notifAlTerminarPrimerUso(false, null), "teléfono nuevo: se activa al terminar el primer uso");
        check(!MiniPolicy.notifAlTerminarPrimerUso(true, null), "TV: nunca");
        check(!MiniPolicy.notifAlTerminarPrimerUso(false, false), "ya la desactivó: no se fuerza");
        check(!MiniPolicy.notifAlTerminarPrimerUso(false, true), "ya activada: nada que hacer");
        eq("no-hace-falta", MiniPolicy.permisoNotif(32, false), "Android 12: sin permiso");
        eq("denegado", MiniPolicy.permisoNotif(33, false), "Android 13 sin permiso");
        eq("concedido", MiniPolicy.permisoNotif(34, true), "Android 14 con permiso");
    }

    /** Actualización desde 2.3.1 (u otra anterior): no se pisa lo configurado ni cambia el comportamiento. */
    static void actualizacionDesde231() {
        // teléfono ya configurado que nunca activó la notificación
        check(MiniPolicy.autoMiniInicial(false, true), "teléfono existente: conserva la miniatura automática que tenía");
        eq(Boolean.FALSE, MiniPolicy.notifMigrada(null, true), "teléfono existente sin notificación: queda desactivada explícitamente");
        check(!MiniPolicy.notifAlTerminarPrimerUso(false, MiniPolicy.notifMigrada(null, true)), "y un primer uso posterior (Olvidar cuenta) no la enciende");
        // teléfono existente con la notificación activada
        eq(null, MiniPolicy.notifMigrada(true, true), "notificación activada: no se toca");
        eq(null, MiniPolicy.notifMigrada(false, true), "notificación desactivada a mano: no se toca");
        // instalación nueva
        check(!MiniPolicy.autoMiniInicial(false, false), "teléfono nuevo: miniatura automática desactivada");
        eq(null, MiniPolicy.notifMigrada(null, false), "teléfono nuevo: la notificación se decide al terminar el primer uso");
        check(MiniPolicy.autoMiniInicial(true, false) && MiniPolicy.autoMiniInicial(true, true), "TV: siempre activada");
    }

    // ------------------------------------------------------------------
    // 2.4.0: actualizaciones desde GitHub Releases
    // ------------------------------------------------------------------
    static final String SHA = "3fa1c0de9b8e7d6c5b4a39281706f5e4d3c2b1a0ffeeddccbbaa998877665544";
    static final String CERT = "9661017c5363eab4b7ac92febdf9e16ffa5ce709f2a3f3ba7dae7a521f1bfa10";

    static String releaseJson(String tag, String hostJson, String hostApk, String version) {
        return "{\"tag_name\":\"" + tag + "\",\"draft\":false,\"prerelease\":false,\"assets\":["
                + "{\"name\":\"GlucoVista-" + version + ".apk\",\"browser_download_url\":\"https://" + hostApk + "/hleivac/glucovista/releases/download/" + tag + "/GlucoVista-" + version + ".apk\"},"
                + "{\"name\":\"glucovista-version.json\",\"browser_download_url\":\"https://" + hostJson + "/hleivac/glucovista/releases/download/" + tag + "/glucovista-version.json\"}]}";
    }

    static String infoJson(int vc, String vn, String apk, String sha, long size, int minSdk, String cert) {
        return "{\"versionCode\":" + vc + ",\"versionName\":\"" + vn + "\",\"apk\":\"" + apk + "\",\"sha256\":\"" + sha + "\",\"size\":" + size
                + ",\"minSdk\":" + minSdk + ",\"certSha256\":\"" + cert + "\",\"notas\":\"Ventana flotante nueva.\"}";
    }

    static Actualizacion.Info infoValida() {
        Actualizacion.Release rel = Actualizacion.leerRelease(releaseJson("v2.4.1", "github.com", "github.com", "2.4.1"));
        return Actualizacion.leerInfo(infoJson(27, "2.4.1", "GlucoVista-2.4.1.apk", SHA, 250000, 21, CERT), rel);
    }

    static void actVersiones() {
        eq(1, Actualizacion.compararVersiones("2.10.0", "2.9.3"), "2.10.0 > 2.9.3 (numérico, no texto)");
        eq(-1, Actualizacion.compararVersiones("2.4.0", "2.4.1"), "2.4.0 < 2.4.1");
        eq(0, Actualizacion.compararVersiones("2.4.0", "2.4.0"), "iguales");
        eq(-1, Actualizacion.compararVersiones("v2.4", "2.4.0"), "texto inválido es el menor");
        eq(1, Actualizacion.compararVersiones("3.0.0", "2.99.99"), "mayor manda");
        eq("hleivac/glucovista", Actualizacion.REPO, "repositorio");
        eq("https://api.github.com/repos/hleivac/glucovista/releases/latest", Actualizacion.ENDPOINT, "endpoint");
    }

    static void actHosts() {
        for (String u : new String[]{"https://api.github.com/repos/x", "https://github.com/a/b/releases/download/v1/x.apk",
                "https://objects.githubusercontent.com/github-production-release-asset/1?x=1", "https://release-assets.githubusercontent.com/a",
                "https://GitHub.com/a", "https://github.com:443/a"}) check(Actualizacion.urlPermitida(u), "permitida: " + u);
        for (String u : new String[]{"http://github.com/a", "https://api.github.com.evil.tld/x", "https://evil.tld/github.com",
                "https://user@github.com/a", "https://github.com@evil.tld/a", "https://github.com:8443/a", "https://raw.githubusercontent.com/a",
                "ftp://github.com/a", "https://githubusercontent.com/a", "javascript:alert(1)", "", null}) check(!Actualizacion.urlPermitida(u), "rechazada: " + u);
        eq("https://github.com/otra", Actualizacion.redireccion("https://github.com/a/b", "/otra"), "redirección relativa");
        eq("https://objects.githubusercontent.com/x", Actualizacion.redireccion("https://github.com/a", "https://objects.githubusercontent.com/x"), "redirección a host permitido");
        eq(null, Actualizacion.redireccion("https://github.com/a", "https://evil.tld/x.apk"), "redirección a otro host: rechazada");
        eq(null, Actualizacion.redireccion("https://github.com/a", "http://objects.githubusercontent.com/x"), "redirección a http: rechazada");
        eq(null, Actualizacion.redireccion("https://github.com/a", "//evil.tld/x"), "redirección sin esquema: rechazada");
        eq(null, Actualizacion.redireccion("https://github.com/a", null), "sin Location");
    }

    static void actRelease() {
        Actualizacion.Release r = Actualizacion.leerRelease(releaseJson("v2.4.1", "github.com", "github.com", "2.4.1"));
        check(r != null && "v2.4.1".equals(r.tag) && r.urlJson.endsWith("/glucovista-version.json"), "release válida");
        check(Actualizacion.leerRelease(releaseJson("v2.4.1", "evil.tld", "github.com", "2.4.1")) == null, "JSON en un host no permitido: rechazada");
        check(Actualizacion.leerRelease(releaseJson("2.4.1", "github.com", "github.com", "2.4.1")) == null, "etiqueta sin v: rechazada");
        check(Actualizacion.leerRelease(releaseJson("v2.4.1", "github.com", "github.com", "2.4.1").replace("\"draft\":false", "\"draft\":true")) == null, "borrador: ignorada");
        check(Actualizacion.leerRelease(releaseJson("v2.4.1", "github.com", "github.com", "2.4.1").replace("\"prerelease\":false", "\"prerelease\":true")) == null, "prerelease: ignorada");
        check(Actualizacion.leerRelease("{\"tag_name\":\"v2.4.1\",\"assets\":[]}") == null, "sin el JSON de GlucoVista");
        check(Actualizacion.leerRelease("<html>") == null, "no JSON");
        StringBuilder hondo = new StringBuilder();
        for (int i = 0; i < 100; i++) hondo.append('[');
        check(Actualizacion.leerRelease(hondo.toString()) == null, "JSON demasiado anidado");
    }

    static void actInfo() {
        Actualizacion.Release rel = Actualizacion.leerRelease(releaseJson("v2.4.1", "github.com", "github.com", "2.4.1"));
        Actualizacion.Info i = infoValida();
        check(i != null && i.versionCode == 27 && "2.4.1".equals(i.versionName) && i.size == 250000 && i.minSdk == 21, "JSON de versión válido");
        check(i != null && i.urlApk.endsWith("/GlucoVista-2.4.1.apk"), "URL de la APK tomada de la release");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.1", "GlucoVista-2.4.1.apk", SHA, 250000, 21, CERT.toUpperCase().replaceAll("(..)(?!$)", "$1:")), rel) != null, "certSha256 con «:» y mayúsculas");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.2", "GlucoVista-2.4.2.apk", SHA, 250000, 21, CERT), rel) == null, "versión distinta de la etiqueta");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.1", "otra.apk", SHA, 250000, 21, CERT), rel) == null, "nombre de APK inesperado");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.1", "GlucoVista-2.4.1.apk", "xyz", 250000, 21, CERT), rel) == null, "sha256 inválido");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.1", "GlucoVista-2.4.1.apk", SHA, 26L * 1024 * 1024, 21, CERT), rel) == null, "más de 25 MB");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.1", "GlucoVista-2.4.1.apk", SHA, 250000, 19, CERT), rel) == null, "minSdk imposible");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.1", "GlucoVista-2.4.1.apk", SHA, 250000, 21, CERT).replace("27,", "27.5,"), rel) == null, "versionCode no entero");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.1", "GlucoVista-2.4.1.apk", SHA, 250000, 21, CERT).replace("\"versionCode\":27", "\"versionCode\":\"NaN\""), rel) == null, "versionCode NaN");
        check(Actualizacion.leerInfo("{\"versionCode\":27}", rel) == null, "faltan campos");
        Actualizacion.Release sinApk = Actualizacion.leerRelease("{\"tag_name\":\"v2.4.1\",\"assets\":[{\"name\":\"glucovista-version.json\",\"browser_download_url\":\"https://github.com/x.json\"}]}");
        check(Actualizacion.leerInfo(infoJson(27, "2.4.1", "GlucoVista-2.4.1.apk", SHA, 250000, 21, CERT), sinApk) == null, "la release no trae la APK");
    }

    static void actEstados() {
        eq(null, Actualizacion.estadoHttp(200), "200: seguir");
        eq(Actualizacion.NO_PUBLICADO, Actualizacion.estadoHttp(404), "404 (repo privado o sin releases)");
        eq(Actualizacion.NO_PUBLICADO, Actualizacion.estadoHttp(403), "403");
        eq(Actualizacion.LIMITE, Actualizacion.estadoHttp(429), "429 límite");
        eq(Actualizacion.ERROR, Actualizacion.estadoHttp(500), "500");
        check(Actualizacion.esperarTrasHttp(403) && Actualizacion.esperarTrasHttp(429) && !Actualizacion.esperarTrasHttp(404), "403/429: esperar a mañana");
        eq(Actualizacion.MSG_NO_PUBLICADO, Actualizacion.mensaje(Actualizacion.NO_PUBLICADO, null), "mensaje repo aún privado");
        eq(Actualizacion.MSG_SIN_RED, Actualizacion.mensaje(Actualizacion.SIN_RED, null), "mensaje sin conexión");
        eq(Actualizacion.MSG_AL_DIA, Actualizacion.mensaje(Actualizacion.AL_DIA, null), "mensaje al día");
        Actualizacion.Info i = infoValida();
        eq("Versión 2.4.1 disponible.", Actualizacion.mensaje(Actualizacion.NUEVA, i), "mensaje versión disponible");
        eq(Actualizacion.NUEVA, Actualizacion.comparar(i, 26, 30), "más nueva que la instalada (26)");
        eq(Actualizacion.AL_DIA, Actualizacion.comparar(i, 27, 30), "misma versión: al día");
        eq(Actualizacion.AL_DIA, Actualizacion.comparar(i, 30, 30), "nunca ofrecer una versión anterior");
        i.minSdk = 26;
        eq(Actualizacion.AL_DIA, Actualizacion.comparar(i, 26, 21), "la nueva necesita Android 8: no se ofrece en Android 5");
    }

    static void actFrecuencia() {
        long t = NOW;
        check(Actualizacion.tocaBuscar(true, 0, 0, t), "nunca buscó: busca");
        check(!Actualizacion.tocaBuscar(true, t - 3600, 0, t), "hace 1 h: no");
        check(Actualizacion.tocaBuscar(true, t - 86400, 0, t), "hace 24 h: sí");
        check(!Actualizacion.tocaBuscar(false, 0, 0, t), "solo manual: nunca automática");
        check(!Actualizacion.tocaBuscar(true, 0, t + 60, t), "durante la espera por límite: no");
        check(Actualizacion.tocaBuscar(true, t + 9999, 0, t), "reloj atrasado: se vuelve a buscar");
        check(!Actualizacion.manualPermitida(t + 60, t) && Actualizacion.manualPermitida(t, t), "manual respeta la espera por límite");
        eq(t + 60L, Actualizacion.manana(t, 1439), "23:59 -> espera hasta las 00:00");
        eq(t + 1440L * 60, Actualizacion.manana(t, 0), "00:00 -> hasta el día siguiente");
    }

    static void actVerificar() {
        Actualizacion.Info i = infoValida();
        String P = Actualizacion.PAQUETE;
        eq(null, Actualizacion.verificar(SHA, i, 250000, P, 27, 26, CERT, CERT, 21, 30), "todo correcto");
        check(Actualizacion.verificar("00" + SHA.substring(2), i, 250000, P, 27, 26, CERT, CERT, 21, 30).contains("SHA-256"), "sha distinto");
        check(Actualizacion.verificar(SHA, i, 249999, P, 27, 26, CERT, CERT, 21, 30).contains("tamaño"), "tamaño distinto");
        check(Actualizacion.verificar(SHA, i, 250000, "com.otra.app", 27, 26, CERT, CERT, 21, 30).contains("no es GlucoVista"), "otro paquete");
        check(Actualizacion.verificar(SHA, i, 250000, P, 26, 26, CERT, CERT, 21, 30) != null, "versionCode distinto del publicado");
        check(Actualizacion.verificar(SHA, i, 250000, P, 27, 27, CERT, CERT, 21, 30).contains("más nueva"), "nunca downgrade ni reinstalar la misma");
        String otro = "1e08a903aef9c3a721510b64ec764d01d3d094eb954161b62544ea8f187b5953";
        check(Actualizacion.verificar(SHA, i, 250000, P, 27, 26, otro, CERT, 21, 30).contains("mismo certificado"), "firmada con otra llave (p. ej. la debug)");
        i.certSha256 = otro;
        check(Actualizacion.verificar(SHA, i, 250000, P, 27, 26, CERT, CERT, 21, 30).contains("publicado"), "certificado distinto del JSON aunque coincida con la app");
        i.certSha256 = CERT;
        check(Actualizacion.verificar(SHA, i, 250000, P, 27, 26, null, CERT, 21, 30) != null, "sin certificado legible");
        check(Actualizacion.verificar(SHA, i, 250000, P, 27, 26, CERT, CERT, 26, 21).contains("Android"), "minSdk de la APK mayor que el equipo");
    }

    /** 6 anclas × desplazamientos × tamaños × pantallas: la ventana siempre queda completa dentro. */
    static void ventanaColocacion() {
        int[][] pantallas = {{1920, 1080}, {3840, 2160}, {1080, 2400}, {2400, 1080}, {1280, 720}};
        float[] dens = {2f, 3f, 2.625f, 2.625f, 1f};
        boolean[] tv = {true, true, false, false, true};
        int[][] ventanas = {{136, 45}, {180, 56}, {234, 73}};   // dp: pequeño, mediano, grande
        int[] despl = {-1, 0, 35, 120, 250};
        int casos = 0;
        for (int p = 0; p < pantallas.length; p++) for (String pos : VentanaFlotante.POSICIONES) for (int[] v : ventanas) for (int dx : despl) for (int dy : despl) {
            int W = pantallas[p][0], H = pantallas[p][1], w = Math.round(v[0] * dens[p]), h = Math.round(v[1] * dens[p]);
            int[] c = VentanaFlotante.colocar(W, H, w, h, dens[p], tv[p], pos, dx, dy);
            int[] r = VentanaFlotante.rectangulo(W, H, w, h, c);
            if (!(r[0] >= 0 && r[1] >= 0 && r[2] <= W && r[3] <= H)) {
                check(false, "fuera de pantalla: " + W + "x" + H + " " + pos + " dx " + dx + " dy " + dy + " -> " + java.util.Arrays.toString(r));
            }
            casos++;
        }
        check(casos == 5 * 6 * 3 * 25, "casos de colocación: " + casos);
        // valores concretos
        int[] c = VentanaFlotante.colocar(1920, 1080, 360, 112, 2f, true, "ar-izq", -1, -1);
        check(c[0] == 0 && c[1] == 0 && c[2] == 67 && c[3] == 43, "TV 1080p, arriba izquierda, zona segura (3,5 % / 4 %)");
        c = VentanaFlotante.colocar(1920, 1080, 360, 112, 2f, true, "ab-cen", 100, 0);
        int[] r = VentanaFlotante.rectangulo(1920, 1080, 360, 112, c);
        check(c[0] == 1 && c[2] == 0 && r[0] == 780 && r[3] == 1080, "abajo al centro, pegada al borde (0 %): " + java.util.Arrays.toString(r));
        c = VentanaFlotante.colocar(1920, 1080, 360, 112, 2f, true, "ar-der", 0, 0);
        r = VentanaFlotante.rectangulo(1920, 1080, 360, 112, c);
        check(r[2] == 1920 && r[1] == 0, "arriba derecha con 0 %: pegada a la esquina");
        c = VentanaFlotante.colocar(1920, 1080, 360, 112, 2f, true, "ar-der", 250, 250);
        check(c[2] == 480 && c[3] == 270, "25 % del ancho y del alto");
        c = VentanaFlotante.colocar(400, 300, 360, 112, 1f, false, "ar-izq", 250, 250);
        check(c[2] == 40 && c[3] == 75, "recorte: 25 % no saca la ventana de una pantalla chica");
        c = VentanaFlotante.colocar(300, 300, 360, 112, 1f, false, "ar-der", 100, 0);
        check(c[2] == 0, "ventana más ancha que la pantalla: queda en el borde");
        c = VentanaFlotante.colocar(1080, 2400, 473, 147, 2.625f, false, "ab-der", -1, -1);
        check(c[2] == 32 && c[3] == 144, "teléfono vertical abajo derecha: zona automática (3 % / 6 %)");
        check(VentanaFlotante.centro("ar-cen") && !VentanaFlotante.centro("ar-izq"), "centro");
        eq(35, VentanaFlotante.desplAuto(true, "ar-izq")[0], "desplazamiento automático TV");
        eq(60, VentanaFlotante.desplAuto(false, "ab-izq")[1], "desplazamiento automático teléfono abajo");
    }

    /** Migración del valor por defecto: arriba derecha -> arriba izquierda, salvo elección explícita. */
    static void ventanaMigracionPosicion() throws Exception {
        eq("ar-izq", VentanaFlotante.posicionCargada(null, false), "sin valor: arriba izquierda");
        eq("ar-izq", VentanaFlotante.posicionCargada("ar-der", false), "antiguo por defecto sin elegir: pasa a arriba izquierda");
        eq("ar-der", VentanaFlotante.posicionCargada("ar-der", true), "arriba derecha elegida explícitamente: se respeta");
        eq("ab-izq", VentanaFlotante.posicionCargada("ab-izq", false), "otra posición (2.3.x): se respeta");
        eq("ar-izq", VentanaFlotante.posicionCargada("centro", false), "valor dañado: por defecto");
        KeyValue kv = new KeyValue.Memory();
        kv.put("floatPos", "ar-der");                 // instalación 2.3.x con el valor por defecto guardado
        Settings s = Settings.load(kv);
        eq("ar-izq", s.floatPos, "actualización desde 2.3.x: arriba izquierda");
        check(!s.floatPosSet, "sin marca de elegido");
        Settings m = s.merged(Json.obj(Json.parse("{\"floatPos\":\"ar-der\",\"floatPosSet\":true,\"floatDx\":0,\"floatDy\":120}")));
        m.save(kv);
        Settings l = Settings.load(kv);
        check("ar-der".equals(l.floatPos) && l.floatPosSet && l.floatDx == 0 && l.floatDy == 120, "elegida en 2.4.0: se respeta al volver a cargar");
        Settings x = s.merged(Json.obj(Json.parse("{\"floatDx\":999,\"floatDy\":-7}")));
        check(x.floatDx == 250 && x.floatDy == -1, "desplazamientos acotados (0–25 % o automático)");
    }
}
