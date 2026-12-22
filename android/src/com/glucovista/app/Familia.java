package com.glucovista.app;

import java.util.ArrayList;
import java.util.List;

/**
 * Personas extra de la vista Familia: hasta 4 sitios de Nightscout, cada uno con nombre,
 * dirección y token opcional. El token se guarda cifrado (claves f0.token … f3.token de un
 * SecretKeyValue) y nunca vuelve a la interfaz. Puro (sin Android) para poder probarlo.
 * Las personas que sigue una cuenta de LibreLinkUp no se guardan aquí: se leen de la cuenta.
 */
public final class Familia {
    public static final int MAX = 4;
    /** Todo va cifrado: nombre, dirección y token (son datos de salud de otras personas). */
    public static final String[] SECRETOS = {"f0.token", "f1.token", "f2.token", "f3.token",
            "f0.nombre", "f1.nombre", "f2.nombre", "f3.nombre", "f0.url", "f1.url", "f2.url", "f3.url"};

    public static final class Persona {
        public String nombre = "", url = "", token = "";
    }

    private final KeyValue kv;

    public Familia(KeyValue kv) { this.kv = kv; }

    public synchronized List<Persona> lista() {
        List<Persona> out = new ArrayList<Persona>();
        for (int i = 0; i < MAX; i++) {
            String u = kv.get("f" + i + ".url", "");
            if (u == null || u.length() == 0) continue;
            Persona p = new Persona();
            p.url = u;
            p.nombre = kv.get("f" + i + ".nombre", "");
            p.token = kv.get("f" + i + ".token", "");
            out.add(p);
        }
        return out;
    }

    /** Agrega una persona. Valida como en Ajustes: dirección usable y el token solo por https o red local. */
    public synchronized void agregar(String nombre, String url, String token) throws GlucoException {
        List<Persona> l = lista();
        if (l.size() >= MAX) throw new GlucoException("Se pueden agregar hasta " + MAX + " personas.");
        String n = nombre == null ? "" : nombre.trim();
        if (n.length() == 0) throw new GlucoException("Escribe el nombre de la persona.");
        if (n.length() > 30) n = n.substring(0, 30);
        String u = Nightscout.normalizeUrl(url);
        if (u == null) throw new GlucoException("La dirección de Nightscout no es válida.");
        String tk = token == null ? "" : token.trim();
        if (tk.length() > 200) throw new GlucoException("El token es demasiado largo.");
        if (tk.length() > 0 && RedSegura.httpPublico(u)) throw new GlucoException(Nightscout.MSG_HTTP_TOKEN);
        for (Persona p : l) if (Nightscout.destino(p.url).equals(Nightscout.destino(u))) throw new GlucoException("Ese Nightscout ya está en la lista.");
        Persona p = new Persona();
        p.nombre = n; p.url = u; p.token = tk;
        l.add(p);
        escribir(l);
    }

    public synchronized void quitar(int i) {
        List<Persona> l = lista();
        if (i < 0 || i >= l.size()) return;
        l.remove(i);
        escribir(l);
    }

    public synchronized void borrarTodo() { escribir(new ArrayList<Persona>()); }

    private void escribir(List<Persona> l) {
        for (int i = 0; i < MAX; i++) {
            if (i < l.size()) {
                Persona p = l.get(i);
                kv.put("f" + i + ".nombre", p.nombre);
                kv.put("f" + i + ".url", p.url);
                if (p.token.length() > 0) kv.put("f" + i + ".token", p.token); else kv.remove("f" + i + ".token");
            } else {
                kv.remove("f" + i + ".nombre");
                kv.remove("f" + i + ".url");
                kv.remove("f" + i + ".token");
            }
        }
    }
}
