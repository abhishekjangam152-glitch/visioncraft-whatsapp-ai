package com.visioncraft.waai.engine;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the text of a price-list PDF into products. Reads tables by column position
 * (No · Name · Image · Size · Weight · Price, in any order or naming), and falls back to
 * "name …… price" lines for PDFs without a table. Plain Java: the app feeds it the
 * character positions that PdfBox reads; tests feed it the same from a JSON dump.
 */
public final class PdfImport {
    public static final class Ch { public String t; public float x0, x1, top, bottom; public Ch(String t, float x0, float x1, float top, float bottom) { this.t = t; this.x0 = x0; this.x1 = x1; this.top = top; this.bottom = bottom; } }
    static final class W { String t; float x0, x1, top, bottom; float cx() { return (x0 + x1) / 2; } float cy() { return (top + bottom) / 2; } }
    public static final class Page { public int no; public float width, height; public List<Ch> chars = new ArrayList<>(); }
    /** One table row. img = the photo area on the page (x0, top, x1, bottom), or null. */
    public static final class Row { public int page, no; public String name = "", size = "", weight = "", price = ""; public float top, bottom; public float[] img; }

    // ------------------------------------------------------------------ characters → words
    static List<W> words(List<Ch> chars) {
        List<Ch> cs = new ArrayList<>(chars);
        cs.sort((a, b) -> a.top != b.top ? Float.compare(a.top, b.top) : Float.compare(a.x0, b.x0));
        List<List<Ch>> lines = new ArrayList<>(); float lt = -999;
        for (Ch c : cs) { if (lines.isEmpty() || Math.abs(c.top - lt) > 2) { lines.add(new ArrayList<>()); lt = c.top; } lines.get(lines.size() - 1).add(c); }
        List<W> out = new ArrayList<>();
        for (List<Ch> l : lines) {
            l.sort((a, b) -> Float.compare(a.x0, b.x0));
            W w = null;
            for (Ch c : l) {
                boolean space = c.t.trim().isEmpty();
                if (space || w == null || c.x0 - w.x1 > 1.5f) { if (w != null && !w.t.isEmpty()) out.add(w); w = null; if (space) continue; }
                if (w == null) { w = new W(); w.t = ""; w.x0 = c.x0; w.top = c.top; w.bottom = c.bottom; }
                w.t += c.t; w.x1 = Math.max(w.x1, c.x1); w.top = Math.min(w.top, c.top); w.bottom = Math.max(w.bottom, c.bottom);
            }
            if (w != null && !w.t.isEmpty()) out.add(w);
        }
        return out;
    }

    // ------------------------------------------------------------------ table layout from the header line
    static final class Layout { float nameX0 = 76, bName = 309, imgEnd = 377, bSizeWeight = 451, bWeightPrice = 502, htop = 40; boolean hasNo = true, hasImage = true, hasSize = true, hasWeight = true; float[] cols; String[] roles; }
    static String role(String phrase) {
        String p = phrase.toLowerCase(Locale.ROOT).trim();
        if (p.matches("^(no\\.?|sr\\.?( ?no\\.?)?|s\\.? ?no\\.?|sl\\.? ?no\\.?|#|sn)$")) return "no";
        if (p.matches(".*\\b(image|photo|picture|pic)\\b.*")) return "image";
        if (p.matches(".*\\b(price|rate|mrp|amount|cost)\\b.*")) return "price";
        if (p.matches(".*\\b(size|dimension|dimensions)\\b.*")) return "size";
        if (p.matches(".*\\b(weight|wt|qty|quantity|pack|unit|pcs)\\b.*|weight/pc")) return "weight";
        if (p.matches(".*\\b(name|product|item|particulars?|description|details)\\b.*")) return "name";
        return null;
    }
    /** Finds a header line (has a name column and a price column) and works out where each column starts and ends. */
    static Layout layout(List<W> ws) {
        Map<Integer, List<W>> lines = new TreeMap<>();
        for (W w : ws) lines.computeIfAbsent(Math.round(w.top / 3), k -> new ArrayList<>()).add(w);
        for (List<W> line : lines.values()) {
            line.sort((a, b) -> Float.compare(a.x0, b.x0));
            // merge words into phrases ("Name & Nature of the Item", "Price Rs.")
            List<float[]> ph = new ArrayList<>(); List<String> pt = new ArrayList<>();
            for (W w : line) {
                boolean isNoWord = "no".equals(role(w.t)), prevNo = !pt.isEmpty() && "no".equals(role(pt.get(pt.size() - 1)));
                if (!ph.isEmpty() && !isNoWord && !prevNo && w.x0 - ph.get(ph.size() - 1)[1] < 8) { float[] p = ph.get(ph.size() - 1); p[1] = w.x1; p[2] = Math.max(p[2], w.bottom); pt.set(pt.size() - 1, pt.get(pt.size() - 1) + " " + w.t); }
                else { ph.add(new float[]{w.x0, w.x1, w.bottom}); pt.add(w.t); }
            }
            Map<String, float[]> roles = new LinkedHashMap<>();
            for (int i = 0; i < ph.size(); i++) { String r = role(pt.get(i)); if (r != null && !roles.containsKey(r)) roles.put(r, ph.get(i)); }
            if (!roles.containsKey("name") || !roles.containsKey("price") || roles.size() < 3) continue;
            Layout L = new Layout();
            float hb = 0; for (float[] p : ph) hb = Math.max(hb, p[2]);
            L.htop = hb;
            float[] name = roles.get("name"), img = roles.get("image"), size = roles.get("size"), wt = roles.get("weight"), price = roles.get("price");
            L.hasNo = roles.containsKey("no"); L.hasImage = img != null; L.hasSize = size != null; L.hasWeight = wt != null;
            L.nameX0 = name[0];
            // column after the name: name text is left-aligned, so it ends just before the next column's heading
            float next = Float.MAX_VALUE;
            for (float[] p : roles.values()) if (p[0] > name[0] && p[0] < next) next = p[0];
            L.bName = next - 8;
            float c = cxOf(price);
            float sc = size == null ? -1 : cxOf(size), wc = wt == null ? -1 : cxOf(wt);
            L.imgEnd = img == null ? L.bName : (sc > 0 ? (cxOf(img) + sc) / 2 : wc > 0 ? (cxOf(img) + wc) / 2 : (cxOf(img) + c) / 2);
            if (sc > 0 && wc > 0) { L.bSizeWeight = (sc + wc) / 2; L.bWeightPrice = (wc + c) / 2 - 1; }
            else if (sc > 0) { L.bSizeWeight = (sc + c) / 2; L.bWeightPrice = L.bSizeWeight; }
            else if (wc > 0) { L.bSizeWeight = L.imgEnd; L.bWeightPrice = (wc + c) / 2 - 1; }
            else { L.bSizeWeight = L.imgEnd; L.bWeightPrice = L.imgEnd; }
            return L;
        }
        return null;
    }
    static float cxOf(float[] p) { return (p[0] + p[1]) / 2; }
    static boolean isNo(W w, Layout L) { return L.hasNo && w.x1 < L.nameX0 - 1 && w.t.matches("\\d{1,4}"); }

    static List<String> lines(List<W> ws) {
        List<W> s = new ArrayList<>(ws); s.sort((a, b) -> Float.compare(a.top, b.top));
        List<String> out = new ArrayList<>(); List<W> line = new ArrayList<>(); float lt = -999;
        for (W w : s) {
            if (!line.isEmpty() && Math.abs(w.top - lt) > 3) { out.add(join(line)); line = new ArrayList<>(); }
            if (line.isEmpty()) lt = w.top;
            line.add(w);
        }
        if (!line.isEmpty()) out.add(join(line));
        return out;
    }
    static String join(List<W> l) { l.sort((a, b) -> Float.compare(a.x0, b.x0)); StringBuilder b = new StringBuilder(); for (W w : l) { if (b.length() > 0) b.append(' '); b.append(w.t); } return b.toString(); }

    /** All rows of all pages. Pages without a table header use the last header's layout, or plain "name … price" lines. */
    public static List<Row> rows(List<Page> pages) {
        List<Row> out = new ArrayList<>(); Layout last = null; int seq = 0;
        for (Page pg : pages) {
            List<W> ws = words(pg.chars);
            Layout L = layout(ws);
            if (L == null && last != null) { L = new Layout(); copy(last, L); L.htop = 0; }
            if (L == null) { seq = lineRows(pg, ws, out, seq); continue; }
            last = L;
            final Layout LL = L;
            List<W> body = new ArrayList<>();
            for (W w : ws) if (w.top > LL.htop + 1) body.add(w);
            body.sort((a, b) -> a.top != b.top ? Float.compare(a.top, b.top) : Float.compare(a.x0, b.x0));
            // rows are separated by a big vertical gap
            List<List<W>> blocks = new ArrayList<>(); List<W> cur = new ArrayList<>(); float lastBottom = -1;
            for (W w : body) {
                if (!cur.isEmpty() && w.top - lastBottom > 16) { blocks.add(cur); cur = new ArrayList<>(); }
                lastBottom = cur.isEmpty() ? w.bottom : Math.max(lastBottom, w.bottom);
                cur.add(w);
            }
            if (!cur.isEmpty()) blocks.add(cur);
            // a block with several item numbers holds several rows: each word goes to the nearest number
            List<List<W>> split = new ArrayList<>();
            for (List<W> b : blocks) {
                List<W> ns = new ArrayList<>(); for (W w : b) if (isNo(w, LL)) ns.add(w);
                if (ns.size() <= 1) { split.add(b); continue; }
                ns.sort((a, c) -> Float.compare(a.top, c.top));
                List<List<W>> g = new ArrayList<>(); for (int i = 0; i < ns.size(); i++) g.add(new ArrayList<>());
                for (W w : b) { int k = 0; float best = Float.MAX_VALUE; for (int i = 0; i < ns.size(); i++) { float d = Math.abs(w.cy() - ns.get(i).cy()); if (d < best) { best = d; k = i; } } g.get(k).add(w); }
                split.addAll(g);
            }
            List<Row> pageRows = new ArrayList<>();
            for (List<W> b : split) {
                List<W> no = new ArrayList<>(), name = new ArrayList<>(), size = new ArrayList<>(), wt = new ArrayList<>(), price = new ArrayList<>();
                for (W w : b) {
                    float cx = w.cx();
                    if (isNo(w, LL)) no.add(w);
                    else if (cx < LL.bName) name.add(w);
                    else if (cx < LL.imgEnd) continue;                 // text inside the photo column
                    else if (cx < LL.bSizeWeight) size.add(w);
                    else if (cx < LL.bWeightPrice) wt.add(w);
                    else price.add(w);
                }
                Row r = new Row(); r.page = pg.no;
                r.name = clean(String.join(" ", lines(name))); r.size = String.join(" ", lines(size)); r.weight = String.join(" ", lines(wt)); r.price = String.join(" ", lines(price));
                if (LL.hasSize && !LL.hasWeight && r.size.isEmpty()) { r.size = r.weight; r.weight = ""; }
                float t = Float.MAX_VALUE, bo = 0; for (W w : b) { t = Math.min(t, w.top); bo = Math.max(bo, w.bottom); }
                r.top = t; r.bottom = bo;
                if (LL.hasNo) { if (no.isEmpty()) continue; r.no = Integer.parseInt(no.get(0).t); }
                else { if (r.name.isEmpty() || r.price.isEmpty()) continue; r.no = ++seq; }
                if (r.name.isEmpty() && r.price.isEmpty()) continue;
                pageRows.add(r);
            }
            for (int i = 0; i < pageRows.size(); i++) {
                Row r = pageRows.get(i);
                if (!LL.hasImage) continue;
                float a = i > 0 ? (pageRows.get(i - 1).bottom + r.top) / 2 : LL.htop + 2;
                float bb = i + 1 < pageRows.size() ? (r.bottom + pageRows.get(i + 1).top) / 2 : pg.height - 30;
                r.img = new float[]{LL.bName + 4, a, LL.imgEnd + (LL.bSizeWeight - LL.imgEnd) * 0.4f, bb};
            }
            out.addAll(pageRows);
        }
        return out;
    }
    static void copy(Layout a, Layout b) { b.nameX0 = a.nameX0; b.bName = a.bName; b.imgEnd = a.imgEnd; b.bSizeWeight = a.bSizeWeight; b.bWeightPrice = a.bWeightPrice; b.hasNo = a.hasNo; b.hasImage = a.hasImage; b.hasSize = a.hasSize; b.hasWeight = a.hasWeight; }

    static final Pattern LINE_PRICE = Pattern.compile("^(.{3,}?)[\\s.:\\-–_]*(?:₹|Rs\\.?|INR|MRP)?\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?)\\s*(?:/-|rs|rupees)?\\s*$", Pattern.CASE_INSENSITIVE);
    /** PDFs without a table: every line that ends with a price is a product. */
    static int lineRows(Page pg, List<W> ws, List<Row> out, int seq) {
        Map<Integer, List<W>> m = new TreeMap<>();
        for (W w : ws) m.computeIfAbsent(Math.round(w.top / 3), k -> new ArrayList<>()).add(w);
        for (List<W> l : m.values()) {
            String t = join(l).trim();
            if (!t.matches(".*(₹|Rs|INR|MRP|/-|\\d{2,}\\s*$).*")) continue;
            Matcher x = LINE_PRICE.matcher(t);
            if (!x.matches()) continue;
            String name = x.group(1).replaceAll("^\\d{1,4}[.)\\s]+", "").replaceAll("[\\s.:\\-–_]+$", "").trim();
            if (name.length() < 3 || !name.matches(".*\\p{L}.*") || name.toLowerCase(Locale.ROOT).matches("(total|sub ?total|grand total|gst|tax|discount|page \\d+).*")) continue;
            Row r = new Row(); r.page = pg.no; r.no = ++seq; r.name = clean(name); r.price = "₹ " + x.group(2);
            float t0 = Float.MAX_VALUE, b0 = 0; for (W w : l) { t0 = Math.min(t0, w.top); b0 = Math.max(b0, w.bottom); }
            r.top = t0; r.bottom = b0;
            out.add(r);
        }
        return seq;
    }

    // ------------------------------------------------------------------ rows → products (sizes, weights, per-gram, ranges)
    static final String NUM = "\\d[\\d,]*(?:\\.\\d+)?";
    static final Pattern P_NUM = Pattern.compile(NUM);
    static final Pattern UNIT_AFTER = Pattern.compile("^\\s*(?:\"|x\\b|X\\b|MM|mm|Gm|gm|GM|ML|Ml|ml|Ltr|Kg|KG|kg|ct|Pc|Rod|\\*|Mukhi|Beads|Stones)");
    static final Pattern LABEL_AFTER = Pattern.compile("^\\s*(?:-|–|₹|Rs)");
    static final Pattern CUR_BEFORE = Pattern.compile("(₹|Rs\\.?)\\s*$");
    static final Pattern PREF_BEFORE = Pattern.compile("(₹|Rs\\.?|-|–)\\s*$");
    static final Map<String, String> LABEL_FIX = new HashMap<>();
    static { LABEL_FIX.put("Alum", "Aluminium"); LABEL_FIX.put("Him", "Himalayan"); LABEL_FIX.put("Ind", "Indian"); }

    static double num(String s) { return Double.parseDouble(s.replace(",", "")); }
    static String fmt(double v) { return v == Math.rint(v) ? String.format(Locale.ENGLISH, "%,.0f", v) : String.format(Locale.ENGLISH, "%,.2f", v).replaceAll("0+$", "").replaceAll("\\.$", ""); }
    static String clean(String s) { return s == null ? "" : s.replaceAll("\\s+", " ").replaceAll("([A-Za-z])- ([A-Za-z])", "$1-$2").trim(); }

    /** [label, low, high(or NaN)] for each price in the text. */
    static List<Object[]> tokens(String t) {
        List<Object[]> out = new ArrayList<>(); int pos = 0;
        Matcher m = P_NUM.matcher(t);
        while (m.find()) {
            int a = m.start(), b = m.end();
            String after = t.substring(b, Math.min(t.length(), b + 8)), before = t.substring(Math.max(0, a - 6), a);
            if (UNIT_AFTER.matcher(after).lookingAt()) continue;
            if (LABEL_AFTER.matcher(after).lookingAt() && !CUR_BEFORE.matcher(before).find()) continue;
            double v = num(m.group());
            if (v < 30 && !PREF_BEFORE.matcher(before).find()) continue;
            out.add(new Object[]{t.substring(pos, a), v, Double.NaN}); pos = b;
        }
        List<Object[]> res = new ArrayList<>();
        for (Object[] o : out) {
            String lab = ((String) o[0]).replaceAll("(₹|Rs\\.?|/-)", " ");
            if (!res.isEmpty() && lab.matches("(?i)\\s*[,/]?\\s*to\\s*")) { res.get(res.size() - 1)[2] = o[1]; continue; }
            lab = lab.replaceAll("\\s+", " ").replaceAll("^[\\s,/:\\-–]+|[\\s,/:\\-–]+$", "");
            res.add(new Object[]{lab, o[1], Double.NaN});
        }
        return res;
    }
    static List<String> splitList(String s) {
        s = s.replaceAll("\\s+", " ").trim().replaceAll("\\s*(?:&|,|/|\\bor\\b)\\s*", "|");
        List<String> parts = new ArrayList<>(); for (String p : s.split("\\|")) if (!p.trim().isEmpty()) parts.add(p.trim());
        if (parts.size() == 1) {
            List<String> sp = new ArrayList<>(); Matcher m = Pattern.compile("\\d+(?:\\.\\d+)?\\s*(?:\"|Gm|Kg|MM)").matcher(parts.get(0));
            while (m.find()) sp.add(m.group());
            if (sp.size() > 1) parts = sp;
        }
        return parts;
    }
    static String weightFor(String label, String wtxt) {
        Matcher m = Pattern.compile(Pattern.quote(label) + "\\s*-?\\s*(\\d[\\d.]*\\s*(?:Gm|Kg|KG))").matcher(wtxt.replaceAll("\\s+", " ").trim());
        return m.find() ? m.group(1) : "";
    }
    public static String shortName(String text) {
        String t = clean(text);
        String[] parts = t.split("\\.\\s");
        String cut = parts[0];
        if (cut.split("\\s+").length <= 2 && parts.length > 1 && parts[1].split("\\s+").length <= 4) cut = cut + " " + parts[1];
        cut = cut.split("\\s(?:Used|Use|USE|Placement|Result|Helps|It is|Improves|Removes|Spreads)\\b", 2)[0];
        cut = cut.replaceAll("^[ .,\\-]+|[ .,\\-]+$", "");
        if (cut.length() < 4) cut = t;
        return (cut.length() > 70 ? cut.substring(0, 70) : cut).trim();
    }

    static final Object[][] CATS = {
        {"aura scanner|dowsing|pendul|lecher|bobber|\\by rod\\b|compass|shakti chakra|lama fera|thermometer", "Aura Scanners & Dowsing"},
        {"bracelet", "Crystal Bracelets"}, {"rudraksh|\\bmala\\b", "Malas & Rudraksha"}, {"manjusha", "Manjusha Boxes"}, {"yantra", "Yantras"},
        {"\\bstrip\\b|\\bstud\\b|\\bspring\\b|\\btape\\b|devta dives", "Mahavastu Strips Tapes & Studs"}, {"geopathic|\\brod\\b", "Geopathic Stress Rods"},
        {"aroma|\\bsage\\b|candle", "Aroma Oils & Sprays"}, {"frame|poster|painting", "Frames & Posters"}, {"wooden|shriparni|shreeparni|shirparni|sagwan", "Wooden Remedies"},
        {"himalaya", "Himalayan Salt"}, {"jiten|bagua|pyra band", "Jiten Pyramids"}, {"\\bclass\\b|course|numerology basic", "Courses"},
        {"navratna|gemstone|moissanite|\\bmani\\b|pearl", "Gemstones & Navratna"}, {"crystal|selenite|pyrite|zibu|tourmaline|amethyst|quartz", "Crystals & Healing"},
        {"statue|idol|polystone|horse|ganesh|kuber|hanuman|radha|shrinaathji|dhanvantari|indra\\b", "Idols & Statues"},
        {"door|entry|swastik pointed|evil eye|toran|kirti", "Door & Entrance Remedies"},
        {"helix|pyramid|arrow plate|swastik plate|blocker", null},
        {"bell|aarti|diya|shankh|gomti|gomati|kawdi|gunja|parad|camphor|kapoor|^moti|havan|singing|sambrani|sarso|surma", "Pooja Items"},
        {"kit|potli|tijori|wind chime|negativity", "Vastu Kits"}, {"copper water|copper bottle|surai", "Copper Vessels"},
        {"\\bbrass\\b|panchadhatu|panchdhatu", "Brass Remedies"}, {"\\bcopper\\b", "Copper Remedies"}, {"alumin|\\bzinc\\b", "Aluminium & Zinc Remedies"},
        {"\\biron\\b|\\blead\\b|kilak", "Iron & Lead Remedies"}, {"metal|tridhatu|lingam|pyramid", "Metal Pyramids & Lingams"},
    };
    static final List<Object[]> CAT_RX = new ArrayList<>();
    static { for (Object[] c : CATS) CAT_RX.add(new Object[]{Pattern.compile((String) c[0]), c[1]}); }
    public static String category(String name) {
        String n = name.toLowerCase(Locale.ROOT); boolean metalOnly = false;
        for (Object[] c : CAT_RX) {
            Pattern p = (Pattern) c[0]; String cat = (String) c[1];
            if (cat == null) { if (p.matcher(n).find()) metalOnly = true; continue; }
            if (metalOnly && (cat.equals("Pooja Items") || cat.equals("Vastu Kits") || cat.equals("Copper Vessels") || cat.equals("Door & Entrance Remedies"))) continue;
            if (p.matcher(n).find()) return cat;
        }
        return "Other";
    }

    /** Products from rows. Codes are prefix + row number (+ -1, -2 for sizes). */
    public static List<Map<String, Object>> products(List<Row> rows, String prefix, String cur) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Row r : rows) {
            String full = clean(r.name), size = r.size.replaceAll("\\s+", " ").trim(), wt = r.weight.replaceAll("\\s+", " ").trim(), ptxt = r.price.replaceAll("\\s+", " ").trim();
            String origWt = wt;
            if (full.isEmpty()) continue;
            wt = wt.replaceAll("^(Pc|PC) 1$", "1 Pc"); size = size.replaceAll("^(Pc|PC) 1$", "1 Pc");
            String base = shortName(full);
            List<String> notes = new ArrayList<>();
            String t = ptxt;
            Matcher m = Pattern.compile("(?:Rs\\.?|₹)\\s*(" + NUM + ")\\s*Per\\s*Pc", Pattern.CASE_INSENSITIVE).matcher(t);
            if (m.find()) { notes.add(cur + fmt(num(m.group(1))) + " per piece"); t = t.replace(m.group(0), " "); }
            Double perkg = null;
            m = Pattern.compile("(?:Rs\\.?|₹)\\s*(" + NUM + ")\\s*per\\s*Kg", Pattern.CASE_INSENSITIVE).matcher(t);
            if (m.find()) { perkg = num(m.group(1)); t = t.replace(m.group(0), " "); notes.add(cur + fmt(perkg) + " per Kg"); }
            Matcher wm = Pattern.compile("(?:Rs\\.?|₹)\\s*(" + NUM + ")\\s*per\\s*Gm", Pattern.CASE_INSENSITIVE).matcher(wt);
            Double perGm = null;
            if (wm.find()) { perGm = num(wm.group(1)); notes.add(cur + fmt(perGm) + " per gram"); wt = ""; }
            boolean perGmPrice = wt.matches("(?i)Per Gm");
            if (perGm != null && ptxt.matches("(?:₹|Rs\\.?)\\s*" + NUM)) {
                Matcher pm = P_NUM.matcher(ptxt);
                if (pm.find() && num(pm.group()) == perGm) { perGmPrice = true; notes.removeIf(x -> x.contains("per gram")); }
            }
            if (wt.matches("(?i).*per\\s*caret.*")) { notes.add("price per carat"); wt = ""; }
            m = Pattern.compile("Per Unit (?:Rs\\.?|₹)\\s*(" + NUM + ")").matcher(wt);
            if (m.find()) { notes.add(cur + fmt(num(m.group(1))) + " per unit"); wt = wt.replaceAll("Per Unit.*", "").trim(); }

            List<Object[]> toks = tokens(t);
            if (toks.isEmpty() && perkg != null) {
                toks.add(new Object[]{"", perkg, Double.NaN}); notes.removeIf(x -> x.contains("per Kg"));
                wt = wt.isEmpty() ? "per Kg" : wt + " · per Kg";
            }
            if (toks.isEmpty()) continue;
            if (toks.size() > 1) {
                boolean unl = true; for (int i = 1; i < toks.size(); i++) if (!((String) toks.get(i)[0]).isEmpty()) unl = false;
                if (unl) for (List<String> lst : Arrays.asList(splitList(size), splitList(wt))) if (lst.size() == toks.size()) { for (int i = 0; i < lst.size(); i++) toks.get(i)[0] = lst.get(i); break; }
                boolean frame = false; for (Object[] x : toks) if (((String) x[0]).toLowerCase(Locale.ROOT).contains("frame")) frame = true;
                if (((String) toks.get(0)[0]).isEmpty() && frame) toks.get(0)[0] = "Without Frame";
                Set<String> uniq = new HashSet<>(); for (Object[] x : toks) uniq.add((String) x[0]);
                if (uniq.size() < toks.size()) {
                    List<String> wl = splitList(wt);
                    if (wl.size() == toks.size()) for (int i = 0; i < wl.size(); i++) {
                        String w2 = wl.get(i).replaceAll("^\\d+(\\.\\d+)?\"\\s*", ""); String l0 = (String) toks.get(i)[0];
                        toks.get(i)[0] = l0.isEmpty() ? w2 : l0 + " (" + w2 + ")";
                    }
                }
            }
            for (Object[] x : toks) x[0] = LABEL_FIX.getOrDefault((String) x[0], (String) x[0]);
            boolean multi = toks.size() > 1;
            List<String> wlAll = splitList(wt);
            for (int i = 0; i < toks.size(); i++) {
                String label = (String) toks.get(i)[0]; double lo = (Double) toks.get(i)[1], hi = (Double) toks.get(i)[2];
                String code = prefix + String.format(Locale.ENGLISH, "%03d", r.no) + (multi ? "-" + (i + 1) : "");
                List<String> vn = new ArrayList<>(notes);
                if (!Double.isNaN(hi)) vn.add(cur + fmt(lo) + " to " + cur + fmt(hi));
                String name; List<String> up = new ArrayList<>();
                if (multi) {
                    name = !label.isEmpty() && !base.toLowerCase(Locale.ROOT).contains(label.toLowerCase(Locale.ROOT)) ? (base + " " + label).trim() : (!label.isEmpty() ? base + " (" + label + ")" : base);
                    String w = !label.isEmpty() && !label.matches(".*(Gm|Kg).*") ? weightFor(label, origWt) : "";
                    if (w.isEmpty() && wlAll.size() == toks.size() && !label.matches(".*(Gm|Kg).*") && wlAll.get(i).matches(".*(Gm|Kg).*"))
                        w = wlAll.get(i).replaceAll("^\\d+(\\.\\d+)?\"\\s*-?\\s*", "");
                    up.add(label.isEmpty() ? size : label);
                    if (!w.isEmpty()) up.add(w);
                    else if (!wt.isEmpty() && wlAll.size() == 1 && !wt.matches(".*\\d+(\\.\\d+)?\"\\s*-.*")) up.add(wt);
                } else {
                    name = base;
                    up.add(size); up.add(wt);
                    if (!label.isEmpty() && !label.equals(size) && !label.equals(wt) && !label.startsWith("Set of")) up.add(label);
                }
                if (perGmPrice) { up.clear(); up.add("per gram"); if (!size.isEmpty()) up.add("pieces " + size); }
                LinkedHashSet<String> uu = new LinkedHashSet<>(); for (String x : up) if (x != null && !x.isEmpty()) uu.add(x);
                String unit = String.join(" · ", uu);
                if (!vn.isEmpty()) unit = (unit.isEmpty() ? "" : unit + " · ") + String.join(" · ", vn);
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("id", code); p.put("name", name.length() > 90 ? name.substring(0, 90) : name); p.put("price", lo); p.put("unit", unit);
                p.put("category", category(full)); p.put("keywords", ""); p.put("description", full); p.put("available", true);
                p.put("_row", r);
                out.add(p);
            }
        }
        return out;
    }

    /** Short code prefix from the file name: "SSV_Price_List.pdf" → "SSV". */
    public static String prefixFor(String fileName) {
        String n = fileName == null ? "" : fileName.replaceAll("(?i)\\.pdf$", "");
        Matcher m = Pattern.compile("[A-Za-z]{2,}").matcher(n);
        String w = m.find() ? m.group() : "P";
        if (w.equalsIgnoreCase("price") || w.equalsIgnoreCase("list") || w.equalsIgnoreCase("catalog") || w.equalsIgnoreCase("catalogue")) { String x = m.find() ? m.group() : "P"; w = x; }
        return w.substring(0, Math.min(3, w.length())).toUpperCase(Locale.ROOT);
    }
}
