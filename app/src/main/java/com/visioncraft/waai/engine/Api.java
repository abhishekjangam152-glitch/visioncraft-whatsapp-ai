package com.visioncraft.waai.engine;

import java.text.SimpleDateFormat;
import java.util.*;

/** Everything the control panel can ask for. Plain Java: the Android bridge and the desktop test server both call this. */
@SuppressWarnings("unchecked")
public class Api {
    public final Store st;
    public final Engine en;
    public final Ai ai;
    public static final String TEST_CHAT = "🧪 Test (you)";
    public Api(Store st, Engine en, Ai ai) { this.st = st; this.en = en; this.ai = ai; }

    public String getState(Map<String, Object> perm, String version) {
        Map<String, Object> m = new LinkedHashMap<>();
        Map<String, Object> cfg = new LinkedHashMap<>(st.config);
        m.put("config", cfg);
        m.put("perm", perm);
        m.put("aiReady", Ai.configured(st.config));
        m.put("version", version);
        Map<String, Object> s = new LinkedHashMap<>();
        long day = startOfDay();
        int chats = 0; for (Map.Entry<String, Object> e : st.chats.entrySet()) if (!e.getKey().equals(TEST_CHAT) && Json.num((Map<String, Object>) e.getValue(), "lastAt", 0) >= day) chats++;
        int orders = 0, pend = 0;
        for (Object o : st.orders) { Map<String, Object> x = (Map<String, Object>) o; if (Json.num(x, "at", 0) >= day) orders++;
            Object p = x.get("payment"); if (p instanceof Map && !Json.str((Map<String, Object>) p, "status", "").equals("Paid") && !Json.str(x, "status", "").equals("Cancelled")) pend++; }
        s.put("chatsToday", chats); s.put("ordersToday", orders); s.put("pendingPay", pend); s.put("products", st.products.size());
        m.put("stats", s);
        List<Object> log = st.log; m.put("log", new ArrayList<>(log.subList(Math.max(0, log.size() - 30), log.size())));
        return Json.stringify(m);
    }
    static long startOfDay() { Calendar c = Calendar.getInstance(); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); return c.getTimeInMillis(); }

    public String getChats() {
        List<Object> out = new ArrayList<>(); long now = System.currentTimeMillis();
        for (Map.Entry<String, Object> e : st.chats.entrySet()) {
            if (e.getKey().equals(TEST_CHAT)) continue;
            Map<String, Object> c = (Map<String, Object>) e.getValue();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", e.getKey()); m.put("lastText", Json.str(c, "lastText", "")); m.put("lastAt", Json.num(c, "lastAt", 0));
            m.put("paused", Json.num(c, "pausedUntil", 0) > now);
            out.add(m);
        }
        out.sort((a, b) -> Double.compare(Json.num((Map<String, Object>) b, "lastAt", 0), Json.num((Map<String, Object>) a, "lastAt", 0)));
        return Json.stringify(out);
    }
    public String getChat(String key) {
        Map<String, Object> c = st.chat(key);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("history", Json.list(c, "history")); m.put("paused", Json.num(c, "pausedUntil", 0) > System.currentTimeMillis());
        return Json.stringify(m);
    }
    public synchronized void setChatPaused(String key, boolean paused) {
        Map<String, Object> c = st.chat(key);
        c.put("pausedUntil", paused ? System.currentTimeMillis() + (long) Json.num(st.config, "pauseMinutes", 120) * 60000L : 0L);
        st.saveChats();
    }
    public String getOrders() { return Json.stringify(st.orders); }
    public String getProducts() { return Json.stringify(st.products); }
    public String getHealth() { return Json.stringify(st.health); }

    public synchronized void saveConfig(String json) {
        Map<String, Object> c = Json.obj(json);
        if (c.isEmpty()) return;
        Store.applyDefaults(c);
        st.config.clear(); st.config.putAll(c); st.saveConfig();
    }
    public synchronized void setBotEnabled(boolean on) { st.config.put("botEnabled", on); st.saveConfig(); st.log(on ? "▶ Bot turned ON" : "⏸ Bot turned OFF"); }

    public String importProductsCsv(String text) {
        try {
            List<Object> ps = Csv.products(text);
            synchronized (this) { st.products.clear(); st.products.addAll(ps); int k = en.cat.autoKeywords(); st.saveProducts(); st.log("🛍️ Imported " + ps.size() + " products (" + k + " keywords added)"); }
            Map<String, Object> r = new LinkedHashMap<>(); r.put("count", ps.size()); return Json.stringify(r);
        } catch (Exception e) {
            Map<String, Object> r = new LinkedHashMap<>(); r.put("error", e.getMessage()); return Json.stringify(r);
        }
    }
    public synchronized int autoKeywords() { int n = en.cat.autoKeywords(); st.saveProducts(); return n; }
    public synchronized void clearProducts() { st.products.clear(); st.saveProducts(); }
    public synchronized void toggleProduct(String id) { Map<String, Object> p = en.cat.byId(id); if (p != null) { p.put("available", !Json.bool(p, "available", true)); st.saveProducts(); } }
    public String searchTest(String q) { return Json.stringify(en.cat.search(q == null ? "" : q, null)); }

    /** Returns {msg} = the text to send the customer (or null). */
    public String setOrderStatus(String id, String status) {
        Map<String, Object> o = en.order(id);
        Map<String, Object> r = new LinkedHashMap<>();
        if (o == null) { r.put("error", "Order not found"); return Json.stringify(r); }
        String block = Engine.statusBlock(Json.str(o, "status", "Placed"), status);
        if (block != null) { r.put("error", block); return Json.stringify(r); }
        r.put("msg", en.setOrderStatus(id, status)); r.put("chat", Json.str(o, "chat", ""));
        return Json.stringify(r);
    }
    /** Edit one product from the app (name, price, unit, category, keywords, description, stock). */
    public synchronized String saveProduct(String json) {
        Map<String, Object> np = Json.obj(json); String id = Json.str(np, "id", "").trim();
        if (id.isEmpty() || Json.str(np, "name", "").trim().isEmpty()) return "{\"error\":\"Name is required\"}";
        Map<String, Object> p = en.cat.byId(Json.str(np, "oldId", id));
        if (p == null) { p = new LinkedHashMap<>(); st.products.add(p); }
        else if (!id.equals(Json.str(p, "id", "")) && en.cat.byId(id) != null) return "{\"error\":\"Another product already has code " + id + "\"}";
        for (String k : new String[]{"id", "name", "unit", "category", "keywords", "description", "image"}) if (np.containsKey(k)) p.put(k, Json.str(np, k, "").trim());
        p.put("price", Json.num(np, "price", 0)); p.put("available", Json.bool(np, "available", true));
        st.saveProducts();
        return "{\"ok\":true}";
    }
    public synchronized void deleteProduct(String id) { st.products.removeIf(o -> Json.str((Map<String, Object>) o, "id", "").equalsIgnoreCase(id)); st.saveProducts(); }
    public void setPayment(String id, String status) { en.setPayment(id, status); }

    public synchronized void saveCamp(String json) {
        Map<String, Object> c = Json.obj(json); String id = Json.str(c, "id", "");
        if (id.isEmpty()) return;
        List<Object> camps = Json.list(st.health, "camps");
        boolean found = false;
        for (int i = 0; i < camps.size(); i++) if (Json.str((Map<String, Object>) camps.get(i), "id", "").equals(id)) { camps.set(i, c); found = true; }
        if (!found) camps.add(c);
        st.saveHealth();
    }
    public synchronized void deleteCamp(String id) { Json.list(st.health, "camps").removeIf(o -> Json.str((Map<String, Object>) o, "id", "").equals(id)); st.saveHealth(); }
    public synchronized void setRegStatus(String token, String campId, String status) {
        for (Object o : Json.list(st.health, "regs")) { Map<String, Object> r = (Map<String, Object>) o; if (Json.str(r, "token", "").equals(token) && Json.str(r, "campId", "").equals(campId)) r.put("status", status); }
        st.saveHealth();
    }

    public String testMessage(String text) { return en.handle(TEST_CHAT, text); }
    public synchronized void resetTest() { st.chats.remove(TEST_CHAT); st.saveChats(); }

    public String testAi() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            List<String[]> h = new ArrayList<>(); h.add(new String[]{"user", "Say hello in one short sentence."});
            r.put("reply", ai.chat(st.config, "You are a helpful assistant.", h));
        } catch (Exception e) { r.put("error", e.getMessage()); }
        return Json.stringify(r);
    }
    public String loadModels() {
        Map<String, Object> r = new LinkedHashMap<>();
        try { r.put("models", ai.models(st.config)); } catch (Exception e) { r.put("error", e.getMessage()); }
        return Json.stringify(r);
    }

    // ---------- CSV exports ----------
    public String exportCsv(String kind) {
        List<String[]> rows = new ArrayList<>();
        SimpleDateFormat f = new SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.ENGLISH);
        if (kind.equals("orders")) {
            rows.add(new String[]{"Order", "Date", "Customer", "WhatsApp", "Items", "Total", "Status", "Payment", "Address"});
            for (Object x : st.orders) { Map<String, Object> o = (Map<String, Object>) x; StringBuilder it = new StringBuilder();
                for (Object i : Json.list(o, "items")) { Map<String, Object> m = (Map<String, Object>) i; if (it.length() > 0) it.append("; "); it.append(Json.str(m, "name", "")).append(" x").append((long) Json.num(m, "qty", 1)); }
                Object p = o.get("payment");
                rows.add(new String[]{Json.str(o, "id", ""), f.format(new Date((long) Json.num(o, "at", 0))), Json.str(o, "customer", ""), Json.str(o, "chat", ""), it.toString(),
                    String.valueOf(Json.num(o, "total", 0)), Json.str(o, "status", ""), p instanceof Map ? Json.str((Map<String, Object>) p, "status", "") : "", Json.str(o, "address", "")}); }
        } else if (kind.equals("regs")) {
            rows.add(new String[]{"Token", "Camp", "Name", "Age", "Gender", "Area", "Concern", "WhatsApp", "Status", "Registered at"});
            for (Object x : Json.list(st.health, "regs")) { Map<String, Object> r = (Map<String, Object>) x;
                rows.add(new String[]{Json.str(r, "token", ""), Json.str(r, "camp", ""), Json.str(r, "name", ""), Json.str(r, "age", ""), Json.str(r, "gender", ""), Json.str(r, "area", ""),
                    Json.str(r, "concern", ""), Json.str(r, "chat", ""), Json.str(r, "status", ""), f.format(new Date((long) Json.num(r, "at", 0)))}); }
        } else {
            rows.add(new String[]{"Code", "Name", "Price", "Unit", "Category", "Keywords", "Description", "In stock"});
            if (kind.equals("template")) {
                rows.add(new String[]{"P001", "Brass Tortoise", "450", "4 inch", "Idols & Statues", "kachua, kasav", "For north direction", "Yes"});
                rows.add(new String[]{"P002", "Copper Pyramid", "320", "3 inch", "Pyramids", "tamba, piramid", "", "Yes"});
            } else for (Object x : st.products) { Map<String, Object> p = (Map<String, Object>) x;
                double pr = Json.num(p, "price", 0);
                rows.add(new String[]{Json.str(p, "id", ""), Json.str(p, "name", ""), pr == Math.rint(pr) ? String.valueOf((long) pr) : String.valueOf(pr), Json.str(p, "unit", ""), Json.str(p, "category", ""),
                    Json.str(p, "keywords", ""), Json.str(p, "description", ""), Json.bool(p, "available", true) ? "Yes" : "No"}); }
        }
        return Csv.write(rows);
    }
    public String exportBackup() {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("app", "visioncraft-whatsapp-ai"); b.put("config", st.config); b.put("products", st.products); b.put("orders", st.orders); b.put("chats", st.chats); b.put("health", st.health);
        return Json.stringify(b);
    }
    public synchronized String importBackup(String text) {
        Map<String, Object> b = Json.obj(text);
        if (!"visioncraft-whatsapp-ai".equals(b.get("app"))) return "{\"error\":\"This is not a WhatsApp AI backup file\"}";
        st.config.clear(); st.config.putAll(Json.map(b, "config")); Store.applyDefaults(st.config);
        st.products.clear(); st.products.addAll(Json.list(b, "products"));
        st.orders.clear(); st.orders.addAll(Json.list(b, "orders"));
        st.chats.clear(); st.chats.putAll(Json.map(b, "chats"));
        st.health.clear(); st.health.putAll(Json.map(b, "health")); Json.list(st.health, "camps"); Json.list(st.health, "regs");
        st.saveAll();
        return "{\"count\":" + st.products.size() + "}";
    }
}
