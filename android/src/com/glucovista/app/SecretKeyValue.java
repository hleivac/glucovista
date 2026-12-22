package com.glucovista.app;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * KeyValue que cifra de forma transparente las claves secretas (contraseña de LibreLinkUp,
 * token de Nightscout, token de sesión). En el almacén solo queda "cifrado1:" + datos cifrados.
 * - Migración: un secreto en texto plano de versiones anteriores se cifra y se reemplaza.
 * - Clave perdida: se borran los secretos cifrados (ya no se pueden leer), se marca
 *   PERDIDOS y se devuelve vacío, para que la interfaz pida la contraseña de nuevo.
 * - Si el cifrado no está disponible, el secreto NO se escribe en texto plano: queda solo
 *   en memoria mientras la app esté abierta.
 */
public final class SecretKeyValue implements KeyValue {
    public static final String PREFIJO = "cifrado1:";
    public static final String PERDIDOS = "_secretos_perdidos";
    public static final String SIN_CIFRADO = "_cifrado_no_disponible";

    private final KeyValue base;
    private final SecretBox box;
    private final Set<String> secretas;
    private static final Map<String, String> SOLO_MEMORIA = new HashMap<String, String>();
    /** clave -> {blob, texto}: evita descifrar a cada rato y guarda solo la versión vigente de cada clave. */
    private final Map<String, String[]> cache = new HashMap<String, String[]>();

    public SecretKeyValue(KeyValue base, SecretBox box, String... secretas) {
        this.base = base;
        this.box = box;
        this.secretas = new HashSet<String>(Arrays.asList(secretas));
    }

    public boolean esSecreta(String k) { return secretas.contains(k); }

    @Override
    public synchronized String get(String key, String def) {
        if (!secretas.contains(key)) return base.get(key, def);
        String raw = base.get(key, null);
        if (raw == null || raw.length() == 0) {
            String mem = SOLO_MEMORIA.get(key);
            return mem != null ? mem : (raw == null ? def : raw);
        }
        if (!raw.startsWith(PREFIJO)) {          // texto plano de una versión anterior: migrar
            put(key, raw);
            return raw;
        }
        String blob = raw.substring(PREFIJO.length());
        String[] c = cache.get(key);
        if (c != null && c[0].equals(blob)) return c[1];
        try {
            String plano = box.decrypt(blob);
            cache.put(key, new String[]{blob, plano});
            return plano;
        } catch (SecretBox.KeyLost e) {
            perderSecretos();
            return def;
        }
    }

    @Override
    public synchronized void put(String key, String value) {
        if (!secretas.contains(key)) { base.put(key, value); return; }
        if (value == null || value.length() == 0) {
            base.remove(key);
            SOLO_MEMORIA.remove(key);
            return;
        }
        try {
            String blob = box.encrypt(value);
            cache.put(key, new String[]{blob, value});
            base.put(key, PREFIJO + blob);
            SOLO_MEMORIA.remove(key);
            base.remove(PERDIDOS);
            base.remove(SIN_CIFRADO);
        } catch (SecretBox.Unavailable e) {
            base.remove(key);                     // nunca en texto plano
            cache.remove(key);
            SOLO_MEMORIA.put(key, value);
            base.put(SIN_CIFRADO, "1");
        }
    }

    @Override
    public synchronized void remove(String key) {
        cache.remove(key);
        base.remove(key);
        SOLO_MEMORIA.remove(key);
    }

    /** Cifra los secretos que hayan quedado en texto plano (primer arranque tras actualizar). */
    public synchronized int migrar() {
        int n = 0;
        for (String k : secretas) {
            String raw = base.get(k, null);
            if (raw != null && raw.length() > 0 && !raw.startsWith(PREFIJO)) {
                put(k, raw);
                n++;
            }
        }
        return n;
    }

    public synchronized boolean secretosPerdidos() { return "1".equals(base.get(PERDIDOS, null)); }

    public synchronized void olvidarAviso() { base.remove(PERDIDOS); }

    private void perderSecretos() {
        for (String k : secretas) base.remove(k);
        cache.clear();
        box.reset();
        base.put(PERDIDOS, "1");
    }

    /** Para pruebas: limpia la memoria compartida entre instancias. */
    public static synchronized void limpiarMemoria() { SOLO_MEMORIA.clear(); }
}
