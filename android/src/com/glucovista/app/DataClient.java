package com.glucovista.app;

import java.io.IOException;
import java.util.TimeZone;

/**
 * Punto único para pedir lecturas. Independiente de la pantalla: lo usan la
 * interfaz, la ventana flotante y la notificación.
 * - Caché compartida de ~45 s: si varios piden a la vez, se hace una sola consulta real
 *   (el método es synchronized: el segundo espera y recibe la caché).
 * - Conserva la última lectura válida si falla la red (la interfaz decide si ya está vieja).
 */
public final class DataClient {
    public interface Clock { long now(); }

    public static final long CACHE_S = 45;
    public static final long FORCE_MIN_S = 15;
    /** Plazo total de una consulta completa (LibreLinkUp puede necesitar varias peticiones). */
    public static final int PLAZO_CONSULTA_MS = 25000;

    private final Transport http;
    private final KeyValue sessionStore;
    private final Clock clock;

    private Reading cache;
    private String cacheKey;
    private long cacheAt;
    private Reading lastGood;
    private String lastGoodKey;
    /** Cantidad de consultas reales hechas (para pruebas). */
    public int realFetches;

    public DataClient(Transport http, KeyValue sessionStore, Clock clock) {
        this.http = http;
        this.sessionStore = sessionStore;
        this.clock = clock != null ? clock : new Clock() {
            @Override public long now() { return System.currentTimeMillis() / 1000L; }
        };
    }

    public long now() { return clock.now(); }

    public synchronized Reading read(Settings cfg, boolean force) {
        long now = clock.now();
        String key = cfg.fingerprint();
        if (cache != null && key.equals(cacheKey)) {
            long age = now - cacheAt;
            if (age >= 0 && age < CACHE_S && (!force || age < FORCE_MIN_S)) {
                Reading c = cache.copy();
                c.cached = true;
                return c;
            }
        }
        Reading r = fetchNow(cfg, now);
        if (r.ok) {
            lastGood = r;
            lastGoodKey = key;
        } else if (lastGood != null && key.equals(lastGoodKey)) {
            Reading m = lastGood.copy();
            m.ok = false;
            m.error = r.error;
            m.fetchedAt = now;
            r = m;
        }
        cache = r;
        cacheKey = key;
        cacheAt = now;
        return r.copy();
    }

    /** Prueba una configuración sin usar la caché (asistente / ajustes). Si funciona, queda en caché. */
    public synchronized Reading test(Settings cfg) {
        long now = clock.now();
        Reading r = fetchNow(cfg, now);
        if (r.ok) {
            String key = cfg.fingerprint();
            cache = r; cacheKey = key; cacheAt = now;
            lastGood = r; lastGoodKey = key;
        }
        return r.copy();
    }

    /** Olvida caché y última lectura (al cambiar de cuenta o de fuente). */
    public synchronized void olvidar() {
        cache = null;
        cacheKey = null;
        lastGood = null;
        lastGoodKey = null;
    }

    public synchronized void invalidate() {
        cache = null;
        cacheKey = null;
    }

    Reading fetchNow(Settings cfg, long now) {
        String src = cfg.source;
        Reading r;
        try {
            String missing = cfg.missingForSource();
            if (missing != null) throw new GlucoException(missing);
            realFetches++;
            if ("demo".equals(src)) r = Demo.generate(cfg.demoScenario, now);
            else if ("llu".equals(src)) r = new LibreLinkUp(conPlazo(http), sessionStore).fetch(cfg, now, zoneOf(cfg));
            else r = new Nightscout(conPlazo(http)).fetch(cfg, now);
        } catch (GlucoException e) {
            r = Reading.failure(src, e.getMessage(), now);
        } catch (java.net.UnknownHostException e) {
            r = Reading.failure(src, "Sin conexión: no se encontró el servidor. Se reintentará.", now);
        } catch (java.net.SocketTimeoutException e) {
            r = Reading.failure(src, "El servidor tardó demasiado en responder. Se reintentará.", now);
        } catch (javax.net.ssl.SSLException e) {
            r = Reading.failure(src, "No se pudo establecer una conexión segura (certificado).", now);
        } catch (IOException e) {
            r = Reading.failure(src, "Error de red. Se reintentará.", now);
        } catch (Throwable e) {                  // incluye Error (StackOverflowError, OutOfMemoryError): nunca cerrar la app
            r = Reading.failure(src, "Error inesperado al leer los datos.", now);
        }
        if (r.ok && cfg.patientName.length() > 0) r.patient = cfg.patientName;
        return r;
    }

    /** Envuelve el transporte con un plazo común para todas las peticiones de esta consulta. */
    static Transport conPlazo(final Transport base) {
        final long fin = System.currentTimeMillis() + PLAZO_CONSULTA_MS;
        return new Transport() {
            @Override public Response send(String m, String u, java.util.Map<String, String> h, String b) throws IOException {
                long resta = fin - System.currentTimeMillis();
                if (resta <= 0) throw new java.net.SocketTimeoutException("Plazo de la consulta agotado");
                if (base instanceof HttpTransport) return ((HttpTransport) base).send(m, u, h, b, (int) Math.min(resta, HttpTransport.TOTAL_MS));
                return base.send(m, u, h, b);
            }
        };
    }

    static TimeZone zoneOf(Settings cfg) {
        if (cfg.timezone != null && cfg.timezone.length() > 0) {
            TimeZone tz = TimeZone.getTimeZone(cfg.timezone);
            if (!"GMT".equals(tz.getID()) || cfg.timezone.equals("GMT")) return tz;
        }
        return TimeZone.getDefault();
    }
}
