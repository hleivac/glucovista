package com.glucovista.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/** Transporte real con HttpURLConnection (HTTPS validado por el sistema). */
public final class HttpTransport implements Transport {
    private static final int TIMEOUT_MS = 15000;
    private final javax.net.ssl.SSLSocketFactory tls;

    public HttpTransport() { this(null); }

    /** tls: fábrica con raíces adicionales (Android antiguo) o null para la del sistema. */
    public HttpTransport(javax.net.ssl.SSLSocketFactory tls) { this.tls = tls; }
    private static final int MAX_BODY = 4 * 1024 * 1024;

    @Override
    public Response send(String method, String url, Map<String, String> headers, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            if (tls != null && c instanceof javax.net.ssl.HttpsURLConnection) {
                ((javax.net.ssl.HttpsURLConnection) c).setSSLSocketFactory(tls);
            }
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestMethod(method);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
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
                try {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bo.write(buf, 0, n);
                        if (bo.size() > MAX_BODY) throw new IOException("Respuesta demasiado grande");
                    }
                    text = bo.toString("UTF-8");
                } finally {
                    in.close();
                }
            }
            return new Response(code, text);
        } finally {
            c.disconnect();
        }
    }
}
