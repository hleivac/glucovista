package com.glucovista.app;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lector y escritor JSON mínimo, sin dependencias, para que el mismo código
 * funcione en Android y en las pruebas del host.
 * Objetos -> LinkedHashMap, listas -> ArrayList, números -> Long o Double.
 */
public final class Json {
    /** Profundidad máxima de anidamiento: evita StackOverflowError con respuestas hostiles. */
    public static final int MAX_DEPTH = 64;
    private final String s;
    private int i;
    private int depth;

    private Json(String s) { this.s = s; }

    public static Object parse(String text) {
        if (text == null) throw new IllegalArgumentException("JSON nulo");
        Json p = new Json(text);
        p.ws();
        Object v = p.value();
        p.ws();
        if (p.i != p.s.length()) throw new IllegalArgumentException("Texto sobrante en JSON");
        return v;
    }

    /**
     * Igual que parse, pero devuelve null si el texto no es JSON válido.
     * Captura cualquier Throwable (incluidos StackOverflowError u OutOfMemoryError):
     * una respuesta del servidor nunca debe cerrar la app.
     */
    public static Object tryParse(String text) {
        try { return parse(text); } catch (Throwable e) { return null; }
    }

    private void ws() {
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') i++; else break;
        }
    }

    private Object value() {
        if (i >= s.length()) throw new IllegalArgumentException("JSON incompleto");
        char c = s.charAt(i);
        switch (c) {
            case '{': return object();
            case '[': return array();
            case '"': return string();
            case 't': lit("true"); return Boolean.TRUE;
            case 'f': lit("false"); return Boolean.FALSE;
            case 'n': lit("null"); return null;
            default: return number();
        }
    }

    private void lit(String w) {
        if (!s.startsWith(w, i)) throw new IllegalArgumentException("Literal inválido en " + i);
        i += w.length();
    }

    private void entrar() {
        if (++depth > MAX_DEPTH) throw new IllegalArgumentException("JSON demasiado anidado");
    }

    private Map<String, Object> object() {
        entrar();
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        i++; ws();
        if (i < s.length() && s.charAt(i) == '}') { i++; depth--; return m; }
        while (true) {
            ws();
            if (i >= s.length() || s.charAt(i) != '"') throw new IllegalArgumentException("Se esperaba clave en " + i);
            String k = string();
            ws();
            if (i >= s.length() || s.charAt(i) != ':') throw new IllegalArgumentException("Se esperaba ':' en " + i);
            i++; ws();
            m.put(k, value());
            ws();
            if (i >= s.length()) throw new IllegalArgumentException("Objeto sin cerrar");
            char c = s.charAt(i++);
            if (c == '}') { depth--; return m; }
            if (c != ',') throw new IllegalArgumentException("Se esperaba ',' en " + (i - 1));
        }
    }

    private List<Object> array() {
        entrar();
        List<Object> a = new ArrayList<Object>();
        i++; ws();
        if (i < s.length() && s.charAt(i) == ']') { i++; depth--; return a; }
        while (true) {
            ws();
            a.add(value());
            ws();
            if (i >= s.length()) throw new IllegalArgumentException("Lista sin cerrar");
            char c = s.charAt(i++);
            if (c == ']') { depth--; return a; }
            if (c != ',') throw new IllegalArgumentException("Se esperaba ',' en " + (i - 1));
        }
    }

    private String string() {
        StringBuilder b = new StringBuilder();
        i++;
        while (true) {
            if (i >= s.length()) throw new IllegalArgumentException("Texto sin cerrar");
            char c = s.charAt(i++);
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            if (i >= s.length()) throw new IllegalArgumentException("Escape incompleto");
            char e = s.charAt(i++);
            switch (e) {
                case '"': b.append('"'); break;
                case '\\': b.append('\\'); break;
                case '/': b.append('/'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'n': b.append('\n'); break;
                case 'r': b.append('\r'); break;
                case 't': b.append('\t'); break;
                case 'u':
                    if (i + 4 > s.length()) throw new IllegalArgumentException("Escape unicode incompleto");
                    b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    i += 4;
                    break;
                default: throw new IllegalArgumentException("Escape inválido");
            }
        }
    }

    /** Número con la gramática estricta de JSON: -?(0|[1-9]d*)(.d+)?([eE][+-]?d+)? */
    private Object number() {
        int st = i;
        int n = s.length();
        if (i < n && s.charAt(i) == '-') i++;
        int d0 = i;
        while (i < n && dig(s.charAt(i))) i++;
        if (i == d0) throw new IllegalArgumentException("Valor inválido en " + st);
        if (i - d0 > 1 && s.charAt(d0) == '0') throw new IllegalArgumentException("Cero inicial en " + st);
        boolean frac = false;
        if (i < n && s.charAt(i) == '.') {
            frac = true; i++;
            int f0 = i;
            while (i < n && dig(s.charAt(i))) i++;
            if (i == f0) throw new IllegalArgumentException("Decimal incompleto en " + st);
        }
        if (i < n && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
            frac = true; i++;
            if (i < n && (s.charAt(i) == '+' || s.charAt(i) == '-')) i++;
            int e0 = i;
            while (i < n && dig(s.charAt(i))) i++;
            if (i == e0) throw new IllegalArgumentException("Exponente incompleto en " + st);
        }
        String t = s.substring(st, i);
        if (!frac) {
            try { return Long.valueOf(t); } catch (NumberFormatException ignored) { /* muy grande */ }
        }
        Double v = Double.valueOf(t);
        if (v.isInfinite() || v.isNaN()) throw new IllegalArgumentException("Número fuera de rango en " + st);
        return v;
    }

    private static boolean dig(char c) { return c >= '0' && c <= '9'; }

    /** Texto numérico aceptado por num(): solo decimal simple, sin hexadecimal, NaN ni Infinity. */
    private static final java.util.regex.Pattern NUM_TXT =
            java.util.regex.Pattern.compile("-?\\d{1,15}(\\.\\d{1,15})?([eE][+-]?\\d{1,3})?");

    // ------------------------------------------------------------------
    // Escritura
    // ------------------------------------------------------------------
    public static String write(Object v) {
        StringBuilder b = new StringBuilder();
        write(b, v);
        return b.toString();
    }

    @SuppressWarnings("unchecked")
    private static void write(StringBuilder b, Object v) {
        if (v == null) { b.append("null"); return; }
        if (v instanceof String) { quote(b, (String) v); return; }
        if (v instanceof Boolean) { b.append(v.toString()); return; }
        if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) { b.append("null"); return; }
            if (d == Math.rint(d) && Math.abs(d) < 1e15) { b.append((long) d); return; }
            b.append(d);
            return;
        }
        if (v instanceof Number) { b.append(v.toString()); return; }
        if (v instanceof Map) {
            b.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) {
                if (!first) b.append(',');
                first = false;
                quote(b, e.getKey());
                b.append(':');
                write(b, e.getValue());
            }
            b.append('}');
            return;
        }
        if (v instanceof List) {
            b.append('[');
            Iterator<Object> it = ((List<Object>) v).iterator();
            boolean first = true;
            while (it.hasNext()) {
                if (!first) b.append(',');
                first = false;
                write(b, it.next());
            }
            b.append(']');
            return;
        }
        quote(b, v.toString());
    }

    private static void quote(StringBuilder b, String s) {
        b.append('"');
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                case '<': b.append("\\u003c"); break;   // seguro para incrustar en JS/HTML
                case '>': b.append("\\u003e"); break;
                case ' ': b.append("\\u2028"); break;
                case ' ': b.append("\\u2029"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        b.append('"');
    }

    // ------------------------------------------------------------------
    // Accesos cómodos y tolerantes
    // ------------------------------------------------------------------
    @SuppressWarnings("unchecked")
    public static Map<String, Object> obj(Object o) {
        return (o instanceof Map) ? (Map<String, Object>) o : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> arr(Object o) {
        return (o instanceof List) ? (List<Object>) o : null;
    }

    public static Map<String, Object> obj(Map<String, Object> m, String k) {
        return m == null ? null : obj(m.get(k));
    }

    public static List<Object> arr(Map<String, Object> m, String k) {
        return m == null ? null : arr(m.get(k));
    }

    public static String str(Map<String, Object> m, String k) {
        if (m == null) return null;
        Object v = m.get(k);
        if (v == null) return null;
        if (v instanceof String) return (String) v;
        if (v instanceof Double) {
            double d = (Double) v;
            if (d == Math.rint(d)) return String.valueOf((long) d);
        }
        return v.toString();
    }

    /**
     * Número finito (acepta también texto decimal simple como "123" o "5.4").
     * null si no hay, no es número, o es NaN/Infinity/hexadecimal.
     */
    public static Double num(Map<String, Object> m, String k) {
        if (m == null) return null;
        Object v = m.get(k);
        double d;
        if (v instanceof Number) d = ((Number) v).doubleValue();
        else if (v instanceof String) {
            String t = ((String) v).trim();
            if (!NUM_TXT.matcher(t).matches()) return null;
            try { d = Double.parseDouble(t); } catch (NumberFormatException e) { return null; }
        } else return null;
        if (Double.isNaN(d) || Double.isInfinite(d)) return null;
        return d;
    }

    public static boolean bool(Map<String, Object> m, String k) {
        if (m == null) return false;
        Object v = m.get(k);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) return "true".equalsIgnoreCase((String) v) || "1".equals(v);
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        return false;
    }

    public static Map<String, Object> map() { return new LinkedHashMap<String, Object>(); }
}
