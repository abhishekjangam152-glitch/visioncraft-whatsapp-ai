package com.visioncraft.waai.engine;

import java.util.*;
import java.util.regex.Pattern;

/** Products: categories, size groups and search with Hindi/Hinglish synonyms. */
@SuppressWarnings("unchecked")
public final class Catalog {
    private final Store st;
    public Catalog(Store st) { this.st = st; }

    public List<Map<String, Object>> live() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : st.products) if (o instanceof Map && Json.bool((Map<String, Object>) o, "available", true)) out.add((Map<String, Object>) o);
        return out;
    }
    public static String cat(Map<String, Object> p) { String c = Json.str(p, "category", "").trim(); return c.isEmpty() ? "Other" : c; }
    public Map<String, Object> byId(String id) {
        for (Object o : st.products) { Map<String, Object> p = (Map<String, Object>) o; if (Json.str(p, "id", "").equalsIgnoreCase(id)) return p; }
        return null;
    }
    /** Categories in first-seen order with counts of entries (size groups count once). */
    public LinkedHashMap<String, Integer> categories() {
        LinkedHashMap<String, Integer> m = new LinkedHashMap<>();
        for (String[] e : entries(live())) { String c = e[2]; m.put(c, m.getOrDefault(c, 0) + 1); }
        return m;
    }
    /** An "entry" groups size variants: codes like SSV004-1, SSV004-2 share the base SSV004. Returns [key, title, category]. */
    public List<String[]> entries(List<Map<String, Object>> ps) {
        Map<String, Integer> baseCount = new HashMap<>();
        for (Map<String, Object> p : live()) baseCount.merge(base(Json.str(p, "id", "")), 1, Integer::sum);
        LinkedHashMap<String, List<Map<String, Object>>> g = new LinkedHashMap<>();
        for (Map<String, Object> p : ps) g.computeIfAbsent(groupKey(p, baseCount), k -> new ArrayList<>()).add(p);
        List<String[]> out = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : g.entrySet()) {
            List<Map<String, Object>> v = e.getValue();
            out.add(new String[]{ v.size() == 1 ? Json.str(v.get(0), "id", "") : e.getKey(), v.size() == 1 ? Json.str(v.get(0), "name", "") : groupName(v), cat(v.get(0)) });
        }
        return out;
    }
    /** Size variants share a code base (SSV004-1, SSV004-2); other items group when name + category are the same. */
    private String groupKey(Map<String, Object> p, Map<String, Integer> baseCount) {
        String b = base(Json.str(p, "id", ""));
        if (baseCount.getOrDefault(b, 0) > 1) return "G:" + b;
        return "N:" + cat(p) + "\u0001" + Json.str(p, "name", "").trim().toLowerCase(Locale.ROOT);
    }
    public List<Map<String, Object>> group(String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (key.startsWith("G:")) { String b = key.substring(2); for (Map<String, Object> p : live()) if (base(Json.str(p, "id", "")).equals(b)) out.add(p); return out; }
        if (key.startsWith("N:")) {
            Map<String, Integer> bc = new HashMap<>();
            for (Map<String, Object> p : live()) bc.merge(base(Json.str(p, "id", "")), 1, Integer::sum);
            for (Map<String, Object> p : live()) if (groupKey(p, bc).equals(key)) out.add(p);
            return out;
        }
        Map<String, Object> p = byId(key); if (p != null) out.add(p);
        return out;
    }
    static String base(String id) { int d = id.lastIndexOf('-'); return d > 0 && id.substring(d + 1).matches("\\d{1,2}") ? id.substring(0, d) : id; }
    private static String groupName(List<Map<String, Object>> v) {
        // longest common word prefix of the names
        String[] a = Json.str(v.get(0), "name", "").split(" ");
        int n = a.length;
        for (Map<String, Object> p : v) {
            String[] b = Json.str(p, "name", "").split(" "); int k = 0;
            while (k < n && k < b.length && a[k].equalsIgnoreCase(b[k])) k++;
            n = k;
        }
        String s = String.join(" ", Arrays.copyOf(a, Math.max(n, Math.min(3, a.length))));
        return s.replaceAll("[\\s,(\\-]+$", "");
    }
    public double minPrice(String key) { double m = Double.MAX_VALUE; for (Map<String, Object> p : group(key)) m = Math.min(m, Json.num(p, "price", 0)); return m == Double.MAX_VALUE ? 0 : m; }

    // ---------- search ----------
    static final Set<String> STOP = new HashSet<>(Arrays.asList(("price prices rate rates of the a an for what whats is are how much please pls plz kya hai ka ki ke kitna kitne kitni ko do have you i me my want need chahiye send show details detail cost available any to buy give tell about mrp rs search find hello hi hey sir madam bhai ji there in on and or with mujhe muje hame hamein chaiye chahie wala wali").split(" ")));
    static final String[][] DICT = {
        {"tortoise", "kachua kachhua kachuwa kasav turtle"}, {"elephant", "hathi haathi gaj hatti"}, {"cow", "gai gaay gau gomata"}, {"calf", "bachda vasru"},
        {"kamdhenu", "kamadhenu gai gau"}, {"horse", "ghoda ghode ghora ashwa"}, {"camel", "oont unt"}, {"deer", "hiran haran"}, {"tiger", "baagh bagh vagh sher"},
        {"lion", "sher singh simha"}, {"owl", "ullu ulu"}, {"eagle", "garud garuda"}, {"swan", "hans hansa"}, {"rabbit", "khargosh sasa"}, {"bull", "bail nandi"},
        {"nandi", "bail bull"}, {"dolphin", "machli"}, {"peacock", "mor mayur"}, {"love birds", "chidiya pakshi"},
        {"ganesh", "ganpati ganesha ganapati vinayak bappa"}, {"kuber", "kubera kuberji dhan"}, {"laxmi", "lakshmi"}, {"hanuman", "bajrang bajrangbali maruti"},
        {"shiv", "shiva mahadev shankar"}, {"lingam", "shivling shivlinga ling"}, {"radha", "radhe"}, {"krishna", "kanha gopal"},
        {"sun", "surya suraj sooraj"}, {"moon", "chandra chand"}, {"swastik", "swastika sathiya satiya swastic"}, {"shree", "shri sri"}, {"shree yantra", "shriyantra shri_yantra sri_yantra"},
        {"yantra", "yantr jantra yentra"}, {"pyramid", "piramid pyramids"}, {"helix", "spiral"}, {"rudraksh", "rudraksha rudrax"}, {"mala", "maala jaap jap japa"},
        {"bracelet", "kada braslet bracelate band"}, {"pendant", "locket lacket"}, {"ring", "anguthi angoothi"}, {"bell", "ghanti ghanta"}, {"diya", "deepak diwa divo jyot"},
        {"lamp", "diya deepak"}, {"shankh", "conch sankh"}, {"salt", "namak sendha"}, {"copper", "tamba tambe tamra"}, {"brass", "pital peetal pitalachi"},
        {"iron", "loha lokhand"}, {"lead", "seesa sisa"}, {"aluminium", "aluminum almunium"}, {"zinc", "jasta"}, {"crystal", "sphatik spatik kanch"},
        {"pyrite", "money_stone"}, {"tourmaline", "black_stone"}, {"navratna", "ratna ratan nagina nau_ratna"}, {"gemstone", "ratna stone nagina"}, {"coin", "sikka sikke"},
        {"plate", "thali patra"}, {"strip", "patti"}, {"tape", "tep"}, {"rod", "dand"}, {"frame", "photo tasveer chitra"}, {"painting", "photo tasveer chitra"}, {"poster", "photo tasveer"},
        {"seven horse", "saat_ghode 7_horses 7_ghode"}, {"bottle", "lota jug"}, {"camphor", "kapoor kapur karpur"},
        {"sambrani", "dhoop agarbatti"}, {"dhoop", "agarbatti sambrani"}, {"sword", "talwar talvar"}, {"trishul", "trishool"}, {"evil eye", "nazar najar nazar_battu buri_nazar"},
        {"toran", "bandanwar"}, {"door", "darwaza darvaja entrance"}, {"wind chime", "windchime"}, {"tree", "ped vriksh"},
        {"gomti", "gomati"}, {"kawdi", "kaudi kodi cowrie"}, {"gunja", "ratti"}, {"parad", "mercury para"}, {"mirror", "aaina darpan"},
        {"tijori", "locker galla"}, {"cash", "galla paisa"}, {"money", "paisa dhan"}, {"stambh", "pillar khamba"}, {"bagua", "pakwa"}, {"pakwa", "bagua"},
        {"threshold", "umbartha dehli"}, {"compass", "disha_meter"},
        {"tablet", "goli dawai"}, {"medicine", "dawai dawa davai"}, {"syrup", "sirap"}, {"oil", "tel tail"}, {"soap", "sabun"}, {"rice", "chawal"}, {"milk", "doodh dudh"}, {"ghee", "ghi"},
    };
    static final Map<String, Set<String>> SYN = new HashMap<>();
    static final List<String> PHRASES = new ArrayList<>();
    static {
        for (String[] d : DICT) for (String w : d[1].split("\\s+")) { w = w.replace('_', ' '); SYN.computeIfAbsent(w, k -> new LinkedHashSet<>()).add(d[0]); }
        for (String k : SYN.keySet()) if (k.contains(" ")) PHRASES.add(k);
        PHRASES.sort((a, b) -> b.length() - a.length());
    }
    public static List<List<String>> expand(String q) {
        String t = " " + q.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}\\s]", " ").replaceAll("\\s+", " ") + " ";
        List<List<String>> groups = new ArrayList<>();
        for (String ph : PHRASES) if (t.contains(" " + ph + " ")) { List<String> g = new ArrayList<>(); g.add(ph); g.addAll(SYN.get(ph)); groups.add(g); t = t.replace(" " + ph + " ", " "); }
        for (String w : t.trim().split("\\s+")) {
            if (w.length() < 2 || STOP.contains(w)) continue;
            List<String> g = new ArrayList<>(); g.add(w); if (SYN.containsKey(w)) g.addAll(SYN.get(w)); groups.add(g);
        }
        return groups;
    }
    /** Best matches: products that contain the most query words (each word must start a word). */
    public List<Map<String, Object>> search(String q, boolean[] fullOut) {
        List<List<String>> groups = expand(q);
        List<Map<String, Object>> res = new ArrayList<>();
        if (groups.isEmpty()) return res;
        List<List<Pattern>> rx = new ArrayList<>();
        for (List<String> g : groups) {
            List<Pattern> ps = new ArrayList<>();
            for (String w : g) ps.add(w.matches("\\d+") ? Pattern.compile("(^|\\D)" + w + "(\\D|$)") : Pattern.compile("(^|[^\\p{L}\\p{N}])" + Pattern.quote(w)));
            rx.add(ps);
        }
        int top = 0; List<Object[]> scored = new ArrayList<>();
        for (Map<String, Object> p : live()) {
            String name = Json.str(p, "name", "").toLowerCase(Locale.ROOT), kw = Json.str(p, "keywords", "").toLowerCase(Locale.ROOT);
            String hay = name + " " + kw + " " + cat(p).toLowerCase(Locale.ROOT) + " " + Json.str(p, "id", "").toLowerCase(Locale.ROOT) + " " + Json.str(p, "description", "").toLowerCase(Locale.ROOT);
            int hit = 0, inName = 0;
            for (List<Pattern> g : rx) {
                boolean h = false, n = false;
                for (Pattern r : g) { if (!h && r.matcher(hay).find()) h = true; if (!n && (r.matcher(name).find() || r.matcher(kw).find())) n = true; }
                if (h) hit++; if (n) inName++;
            }
            if (hit > 0) { scored.add(new Object[]{p, hit, inName}); top = Math.max(top, hit); }
        }
        final int t = top;
        scored.removeIf(x -> (int) x[1] != t);
        scored.sort((a, b) -> (int) b[2] - (int) a[2]);
        for (Object[] x : scored) res.add((Map<String, Object>) x[0]);
        if (fullOut != null && fullOut.length > 0) fullOut[0] = top == groups.size();
        return res;
    }

    /** Fill keywords from the dictionary for products that have none. Returns how many were filled. */
    public int autoKeywords() {
        int n = 0;
        for (Object o : st.products) {
            Map<String, Object> p = (Map<String, Object>) o;
            if (!Json.str(p, "keywords", "").isEmpty()) continue;
            String name = " " + Json.str(p, "name", "").toLowerCase(Locale.ROOT) + " ";
            LinkedHashSet<String> out = new LinkedHashSet<>();
            for (String[] d : DICT) {
                if (Pattern.compile("[^a-z]" + d[0].replace(" ", "\\s+") + "(?:s|es)?[^a-z]").matcher(name).find())
                    for (String w : d[1].split("\\s+")) out.add(w.replace('_', ' '));
            }
            if (!out.isEmpty()) { p.put("keywords", String.join(", ", new ArrayList<>(out).subList(0, Math.min(20, out.size())))); n++; }
        }
        return n;
    }
}
