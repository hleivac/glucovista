package com.glucovista.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/**
 * Transporte real con HttpURLConnection (HTTPS validado por el sistema).
 * Además de los plazos por operación, cada petición tiene un PLAZO TOTAL: un servidor que
 * responde a goteo no puede retener la consulta (ni congelar la notificación) más de TOTAL_MS.
 */
public final class HttpTransport implements Transport {
    private static final int TIMEOUT_MS = 15000;
    public static final int TOTAL_MS = 25000;
    private static final java.util.Timer VIGIA = new java.util.Timer("gv-plazo", true);
    private final javax.net.ssl.SSLSocketFactory tls;

    public HttpTransport() { this(null); }

    /** tls: fábrica con raíces adicionales (Android antiguo) o null para la del sistema. */
    public HttpTransport(javax.net.ssl.SSLSocketFactory tls) { this.tls = tls; }
    static final int MAX_BODY = 512 * 1024;   // una respuesta real ocupa decenas de KB

    @Override
    public Response send(String method, String url, Map<String, String> headers, String body) throws IOException {
        return send(method, url, headers, body, TOTAL_MS);
    }

    public Response send(String method, String url, Map<String, String> headers, String body, int totalMs) throws IOException {
        URL u = new URL(url);
        boolean http = "http".equalsIgnoreCase(u.getProtocol());
        if (http && url.contains("token=") && !RedSegura.esLocal(u.getHost().replace("[", "").replace("]", ""))) {
            throw new IOException("Token por http:// hacia fuera de la red local");   // defensa adicional (ver Nightscout)
        }
        final HttpURLConnection c = (HttpURLConnection) u.openConnection();
        final long fin = System.currentTimeMillis() + totalMs;
        final boolean[] vencido = {false};
        java.util.TimerTask vigia = new java.util.TimerTask() {
            @Override public void run() {
                vencido[0] = true;
                try { c.disconnect(); } catch (Throwable ignored) { /* ya cerrada */ }
            }
        };
        VIGIA.schedule(vigia, totalMs);
        try {
            if (tls != null && c instanceof javax.net.ssl.HttpsURLConnection) {
                ((javax.net.ssl.HttpsURLConnection) c).setSSLSocketFactory(tls);
            }
            c.setConnectTimeout(Math.min(TIMEOUT_MS, totalMs));
            c.setReadTimeout(Math.min(TIMEOUT_MS, totalMs));
            c.setRequestMethod(method);
            c.setInstanceFollowRedirects(!http);   // por http no se siguen redirecciones (el token va en la URL)
            c.setUseCaches(false);
            c.setRequestProperty("Connection", "close");   // sin conexiones persistentes que haya que vaciar
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            }
            if (body != null) {
                byte[] b = body.getBytes("UTF-8");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(b.length);
                OutputStream os = c.getOutputStream();
                try { os.write(b); } finally { os.close(); }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = "";
            if (in != null) {
                // Ante un error NO se llama a in.close(): en algunas implementaciones intenta
                // vaciar el resto de la respuesta (con un servidor a goteo, para siempre).
                // disconnect() en el finally cierra el socket.
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > MAX_BODY) throw new IOException("Respuesta demasiado grande");
                    if (System.currentTimeMillis() > fin) throw new java.net.SocketTimeoutException("Plazo total agotado");
                }
                text = bo.toString("UTF-8");
                in.close();
            }
            if (vencido[0]) throw new java.net.SocketTimeoutException("Plazo total agotado");
            return new Response(code, text);
        } catch (IOException e) {
            if (vencido[0] || System.currentTimeMillis() > fin) throw new java.net.SocketTimeoutException("Plazo total agotado");
            throw e;
        } catch (RuntimeException e) {          // algunas implementaciones fallan así tras disconnect()
            if (vencido[0]) throw new java.net.SocketTimeoutException("Plazo total agotado");
            throw e;
        } finally {
            vigia.cancel();
            c.disconnect();
        }
    }
}
