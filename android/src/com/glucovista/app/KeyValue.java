package com.glucovista.app;

/** Almacén clave/valor (SharedPreferences en Android, mapa en memoria en pruebas). */
public interface KeyValue {
    String get(String key, String def);
    void put(String key, String value);
    void remove(String key);

    /** Implementación en memoria (pruebas y respaldo). */
    final class Memory implements KeyValue {
        private final java.util.Map<String, String> m = new java.util.HashMap<String, String>();
        @Override public synchronized String get(String key, String def) { String v = m.get(key); return v == null ? def : v; }
        @Override public synchronized void put(String key, String value) { if (value == null) m.remove(key); else m.put(key, value); }
        @Override public synchronized void remove(String key) { m.remove(key); }
    }
}
