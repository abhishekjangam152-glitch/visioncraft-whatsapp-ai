package com.visioncraft.waai.engine;

import java.util.*;

/** CSV read/write and product import (same columns as the PC dashboard). */
public final class Csv {
    public static List<List<String>> parse(String text) {
        List<List<String>> rows = new ArrayList<>();
        if (text == null) return rows;
        if (text.startsWith("﻿")) text = text.substring(1);
        char sep = guessSep(text);
        List<String> row = new ArrayList<>(); StringBuilder f = new StringBuilder(); boolean q = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (q) {
                if (c == '"') { if (i + 1 < text.length() && text.charAt(i + 1) == '"') { f.append('"'); i++; } else q = false; }
                else f.append(c);
            } else if (c == '"') q = true;
            else if (c == sep) { row.add(f.toString()); f.setLength(0); }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(f.toString()); f.setLength(0);
                if (!(row.size() == 1 && row.get(0).isEmpty())) rows.add(row);
                row = new ArrayList<>();
            } else f.append(c);
        }
        if (f.length() > 0 || !row.isEmpty()) { row.add(f.toString()); rows.add(row); }
        return rows;
    }
    private static char guessSep(String t) {
        int nl = t.indexOf('\n'); String first = nl < 0 ? t : t.substring(0, nl);
        int c = count(first, ','), s = count(first, ';'), tab = count(first, '\t');
        return tab > c && tab > s ? '\t' : (s > c ? ';' : ',');
    }
    private static int count(String s, char ch) { int n = 0; for (char c : s.toCharArray()) if (c == ch) n++; return n; }

    private static final String[][] ALIASES = {
        {"id", "code", "id", "sku", "product code", "item code", "product id"},
        {"name", "name", "product", "product name", "item", "item name", "title"},
        {"price", "price", "rate", "mrp", "selling price", "amount", "price (rs)", "price rs"},
        {"unit", "unit", "size", "pack", "qty", "quantity", "weight"},
        {"category", "category", "cat", "type", "group", "section"},
        {"keywords", "keywords", "keyword", "tags", "search words", "other names"},
        {"description", "description", "desc", "details", "about"},
        {"image", "photo", "image", "picture", "image url"},
        {"available", "in stock", "available", "stock", "status", "availability"},
    };

    /** Returns products, or throws with a readable message. */
    public static List<Object> products(String text) {
        List<List<String>> rows = parse(text);
        if (rows.size() < 2) throw new IllegalArgumentException("The file has no product rows.");
        List<String> head = new ArrayList<>();
        for (String h : rows.get(0)) head.add(h.trim().toLowerCase(Locale.ROOT));
        Map<String, Integer> idx = new HashMap<>();
        for (String[] a : ALIASES) for (int k = 1; k < a.length; k++) { int p = head.indexOf(a[k]); if (p >= 0) { idx.put(a[0], p); break; } }
        if (!idx.containsKey("name")) throw new IllegalArgumentException("Could not find a \"Name\" column. First row must be headers: Code, Name, Price, Unit, Category, Keywords, Description, In stock");
        List<Object> out = new ArrayList<>(); Set<String> seen = new HashSet<>(); int auto = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            String name = get(row, idx, "name");
            if (name.isEmpty()) continue;
            Map<String, Object> p = new LinkedHashMap<>();
            String id = get(row, idx, "id").replaceAll("\\s+", "-");
            if (id.isEmpty() || seen.contains(id.toLowerCase(Locale.ROOT))) id = "P" + (++auto);
            seen.add(id.toLowerCase(Locale.ROOT));
            p.put("id", id); p.put("name", name);
            String pr = get(row, idx, "price").replaceAll("[^0-9.]", "");
            double price = 0; try { price = pr.isEmpty() ? 0 : Double.parseDouble(pr); } catch (Exception ignored) {}
            p.put("price", price);
            p.put("unit", get(row, idx, "unit")); p.put("category", get(row, idx, "category"));
            p.put("keywords", get(row, idx, "keywords")); p.put("description", get(row, idx, "description"));
            String img = get(row, idx, "image"); if (img.matches("(?i)https?://.*")) p.put("image", img);
            String av = get(row, idx, "available").toLowerCase(Locale.ROOT);
            p.put("available", !av.matches("no|n|0|false|out|out of stock|na|unavailable"));
            out.add(p);
        }
        return out;
    }
    private static String get(List<String> row, Map<String, Integer> idx, String k) {
        Integer i = idx.get(k); return i == null || i >= row.size() ? "" : row.get(i).trim();
    }

    public static String write(List<String[]> rows) {
        StringBuilder b = new StringBuilder("﻿");
        for (String[] r : rows) {
            for (int i = 0; i < r.length; i++) {
                if (i > 0) b.append(',');
                String v = r[i] == null ? "" : r[i];
                if (v.contains(",") || v.contains("\"") || v.contains("\n")) b.append('"').append(v.replace("\"", "\"\"")).append('"'); else b.append(v);
            }
            b.append("\r\n");
        }
        return b.toString();
    }
}
