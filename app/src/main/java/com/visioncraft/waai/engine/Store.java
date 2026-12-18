package com.visioncraft.waai.engine;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/** All app data, kept as JSON files in the app's private folder. */
@SuppressWarnings("unchecked")
public class Store {
    public final File dir;
    public Map<String, Object> config;
    public List<Object> products;
    public Map<String, Object> chats;     // chatKey -> chat state
    public List<Object> orders;
    public Map<String, Object> health;    // camps, regs
    public List<Object> log;

    public Store(File dir) {
        this.dir = dir; dir.mkdirs();
        config = mapOf(read("config.json"));
        applyDefaults(config);
        products = listOf(read("products.json"));
        chats = mapOf(read("chats.json"));
        orders = listOf(read("orders.json"));
        health = mapOf(read("health.json"));
        Json.list(health, "camps"); Json.list(health, "regs");
        log = listOf(read("log.json"));
    }

    /** Built-in reply texts; the owner can change each one in Settings → Bot messages. */
    public static final Map<String, Object> TEXTS = new LinkedHashMap<>();
    static {
        TEXTS.put("fallback", "🙏 Thank you for your message! Our team will reply to you shortly.");
        TEXTS.put("orderPlaced", "✅ *Order placed!* We'll confirm it shortly.");
        TEXTS.put("paymentThanks", "🙏 Thank you! We received your payment screenshot for order *{order}*. We'll verify it and confirm shortly.");
        TEXTS.put("photoThanks", "🙏 Thank you! Our team will check it and reply to you shortly.");
        TEXTS.put("voice", "🙏 Sorry, I can't listen to voice messages. Please *type* your question and I'll reply right away.");
        TEXTS.put("noPhotos", "🙏 Sorry, we don't have photos of these products yet. Our team can help, just ask!");
    }

    public static void applyDefaults(Map<String, Object> c) {
        def(c, "botEnabled", true);
        def(c, "businessName", "My Business");
        def(c, "businessInfo", "We are a local business. Timings: 10 am to 8 pm, Monday to Saturday.\nAddress: (write your address)\nDelivery: (write delivery areas and charges)");
        def(c, "welcomeMessage", "🙏 Namaste {name}! Welcome to *{business}*.\n\n🛍️ Type *MENU* to see our products & prices\n🔎 Or type a product name, e.g. *{example}*\n💬 Or just ask your question!");
        def(c, "currency", "₹");
        def(c, "deliveryNote", "");
        def(c, "pageSize", 10L);
        def(c, "aiProvider", "gemini");          // gemini | groq | openai | none
        def(c, "aiKey", "");
        def(c, "aiModel", "");
        def(c, "aiBaseUrl", "");                  // for "openai" (OpenRouter, Ollama on PC: http://192.168.1.5:11434/v1)
        def(c, "replyDelaySeconds", 3L);
        def(c, "handoffWords", "agent, talk to owner, baat karni hai, call me, human");
        def(c, "handoffMessage", "Sure 🙏 I'm passing this to our team. Someone will reply to you shortly.");
        def(c, "pauseMinutes", 120L);
        def(c, "ignoreNames", "");
        def(c, "ordersEnabled", true);
        Map<String, Object> pay = Json.map(c, "payment");
        def(pay, "enabled", false); def(pay, "upiId", ""); def(pay, "payeeName", ""); def(pay, "bankName", "");
        def(pay, "accountName", ""); def(pay, "accountNumber", ""); def(pay, "ifsc", ""); def(pay, "note", "Please send the payment screenshot here after paying 🙏");
        def(c, "medicalMode", false);
        def(c, "ownerAlerts", true);
        def(c, "photoBaseUrl", "");
        def(c, "autoSendPhotos", true);
        // look & branding (inside the app; the launcher name/icon come from the branded APK build)
        def(c, "appTitle", "");                   // header title; empty = business name
        def(c, "tagline", "");                    // header subtitle; empty = bot status
        def(c, "brandColor", "#0B5D4E");
        def(c, "accentColor", "#FBBF24");
        def(c, "botName", "");                    // the assistant's own name, e.g. "Riya"
        def(c, "businessType", "");
        def(c, "poweredBy", "Powered by VisionCraft");
        Json.list(c, "quickReplies");
        def(c, "contactNumber", "");              // owner's phone, shown to VisionCraft in the hub
        def(c, "hubUrl", "https://visionncraftt.com/waai/ping.php");
        def(c, "hubKey", "vc-waai-2026");             // [{words:"services, service", reply:"..."}]
        Map<String, Object> tx = Json.map(c, "texts");
        for (Map.Entry<String, Object> e : TEXTS.entrySet()) def(tx, e.getKey(), e.getValue());
    }
    private static void def(Map<String, Object> m, String k, Object v) { if (!m.containsKey(k) || m.get(k) == null) m.put(k, v); }

    private static Map<String, Object> mapOf(Object o) { return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>(); }
    private static List<Object> listOf(Object o) { return o instanceof List ? (List<Object>) o : new ArrayList<>(); }

    private Object read(String name) {
        File f = new File(dir, name);
        if (!f.exists()) return null;
        try { return Json.parse(readText(f)); } catch (Exception e) { return null; }
    }
    public static String readText(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) { return readAll(in); }
    }
    public static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }
    private synchronized void write(String name, Object o) {
        try {
            File tmp = new File(dir, name + ".tmp");
            try (OutputStream out = new FileOutputStream(tmp)) { out.write(Json.stringify(o).getBytes(StandardCharsets.UTF_8)); }
            File f = new File(dir, name);
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
        } catch (IOException e) { /* best effort */ }
    }
    public void saveConfig() { write("config.json", config); }
    public void saveProducts() { write("products.json", products); }
    public void saveChats() { write("chats.json", chats); }
    public void saveOrders() { write("orders.json", orders); }
    public void saveHealth() { write("health.json", health); }
    public void saveAll() { saveConfig(); saveProducts(); saveChats(); saveOrders(); saveHealth(); write("log.json", log); }

    public synchronized void log(String line) {
        String t = new SimpleDateFormat("dd MMM HH:mm", Locale.ENGLISH).format(new Date());
        log.add(t + " | " + line);
        while (log.size() > 400) log.remove(0);
        write("log.json", log);
    }
    public Map<String, Object> chat(String key) {
        Object c = chats.get(key);
        if (c instanceof Map) return (Map<String, Object>) c;
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("name", key); n.put("history", new ArrayList<>()); n.put("pausedUntil", 0L); n.put("lastAt", 0L); n.put("unread", 0L);
        chats.put(key, n);
        return n;
    }
}
