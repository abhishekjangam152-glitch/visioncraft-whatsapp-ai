package com.visioncraft.waai.engine;

import java.util.*;

/** Tiny JSON reader/writer (Map / List / String / Long / Double / Boolean / null). No Android dependency. */
@SuppressWarnings("unchecked")
public final class Json {
    private final String s; private int i;
    private Json(String s) { this.s = s; }

    public static Object parse(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        Json j = new Json(text); j.ws(); Object v = j.val(); return v;
    }
    public static Map<String, Object> obj(String text) {
        Object o = parse(text); return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>();
    }
    public static List<Object> arr(String text) {
        Object o = parse(text); return o instanceof List ? (List<Object>) o : new ArrayList<>();
    }

    private void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
    private Object val() {
        char c = s.charAt(i);
        if (c == '{') { i++; Map<String, Object> m = new LinkedHashMap<>(); ws();
            if (s.charAt(i) == '}') { i++; return m; }
            while (true) { ws(); String k = str(); ws(); i++; /* : */ ws(); m.put(k, val()); ws();
                char d = s.charAt(i++); if (d == '}') return m; } }
        if (c == '[') { i++; List<Object> l = new ArrayList<>(); ws();
            if (s.charAt(i) == ']') { i++; return l; }
            while (true) { ws(); l.add(val()); ws(); char d = s.charAt(i++); if (d == ']') return l; } }
        if (c == '"') return str();
        if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
        if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
        if (s.startsWith("null", i)) { i += 4; return null; }
        int st = i; boolean dbl = false;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) { if (".eE".indexOf(s.charAt(i)) >= 0) dbl = true; i++; }
        String n = s.substring(st, i);
        if (n.isEmpty()) throw new IllegalArgumentException("Bad JSON at " + st);
        if (!dbl) { try { return Long.parseLong(n); } catch (NumberFormatException e) { /* fall through */ } }
        return Double.parseDouble(n);
    }
    private String str() {
        StringBuilder b = new StringBuilder(); i++; // opening quote
        while (true) {
            char c = s.charAt(i++);
            if (c == '"') return b.toString();
            if (c == '\\') {
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': b.append('\n'); break; case 't': b.append('\t'); break; case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break; case 'f': b.append('\f'); break;
                    case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                    default: b.append(e);
                }
            } else b.append(c);
        }
    }

    public static String stringify(Object o) { StringBuilder b = new StringBuilder(); write(b, o); return b.toString(); }
    private static void write(StringBuilder b, Object o) {
        if (o == null) b.append("null");
        else if (o instanceof String) quote(b, (String) o);
        else if (o instanceof Boolean) b.append(o);
        else if (o instanceof Double || o instanceof Float) {
            double d = ((Number) o).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) b.append("0");
            else if (d == Math.rint(d) && Math.abs(d) < 1e15) b.append((long) d); else b.append(d);
        }
        else if (o instanceof Number) b.append(o);
        else if (o instanceof Map) { b.append('{'); boolean f = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) { if (!f) b.append(','); f = false; quote(b, String.valueOf(e.getKey())); b.append(':'); write(b, e.getValue()); }
            b.append('}'); }
        else if (o instanceof Collection) { b.append('['); boolean f = true;
            for (Object x : (Collection<?>) o) { if (!f) b.append(','); f = false; write(b, x); } b.append(']'); }
        else quote(b, String.valueOf(o));
    }
    private static void quote(StringBuilder b, String s) {
        b.append('"');
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            switch (c) {
                case '"': b.append("\\\""); break; case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break; case '\r': b.append("\\r"); break; case '\t': b.append("\\t"); break;
                default: if (c < 0x20 || c == ' ' || c == ' ') b.append(String.format("\\u%04x", (int) c)); else b.append(c);
            }
        }
        b.append('"');
    }

    // ---- small helpers for reading maps ----
    public static String str(Map<String, Object> m, String k, String def) { Object v = m == null ? null : m.get(k); return v == null ? def : String.valueOf(v); }
    public static double num(Map<String, Object> m, String k, double def) {
        Object v = m == null ? null : m.get(k);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) { try { return Double.parseDouble(((String) v).replaceAll("[^0-9.\\-]", "")); } catch (Exception e) { return def; } }
        return def;
    }
    public static boolean bool(Map<String, Object> m, String k, boolean def) {
        Object v = m == null ? null : m.get(k);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) return ((String) v).equalsIgnoreCase("true") || v.equals("1") || ((String) v).equalsIgnoreCase("yes");
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        return def;
    }
    public static Map<String, Object> map(Map<String, Object> m, String k) {
        Object v = m == null ? null : m.get(k);
        if (v instanceof Map) return (Map<String, Object>) v;
        Map<String, Object> n = new LinkedHashMap<>(); if (m != null) m.put(k, n); return n;
    }
    public static List<Object> list(Map<String, Object> m, String k) {
        Object v = m == null ? null : m.get(k);
        if (v instanceof List) return (List<Object>) v;
        List<Object> n = new ArrayList<>(); if (m != null) m.put(k, n); return n;
    }
}
