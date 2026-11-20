package com.glucovista.app;

import java.io.IOException;
import java.util.Map;

/** Transporte HTTP intercambiable (real en la app, simulado en las pruebas). */
public interface Transport {
    final class Response {
        public final int code;
        public final String body;
        public Response(int code, String body) { this.code = code; this.body = body == null ? "" : body; }
    }

    Response send(String method, String url, Map<String, String> headers, String body) throws IOException;
}
