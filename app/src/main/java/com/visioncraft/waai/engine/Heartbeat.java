package com.visioncraft.waai.engine;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Tells the VisionCraft hub (the owner-only dashboard) that this copy of the app is in use:
 * business name, app version, phone model and message counts. Never customer messages or numbers.
 */
public final class Heartbeat {
    private Heartbeat() { }

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(new Date()); }

    /** usage counters: today's and all-time messages / replies. */
    public static synchronized void count(Store st, String what) {
        Map<String, Object> u = Json.map(st.config, "usage");
        String d = today();
        if (!d.equals(Json.str(u, "day", ""))) { u.put("day", d); u.put("msgsToday", 0L); u.put("repliesToday", 0L); }
        u.put(what + "Today", (long) Json.num(u, what + "Today", 0) + 1);
        u.put(what + "Total", (long) Json.num(u, what + "Total", 0) + 1);
        u.put("lastMsgAt", System.currentTimeMillis());
    }

    public static synchronized String installId(Store st) {
        String id = Json.str(st.config, "installId", "");
        if (id.isEmpty()) { id = UUID.randomUUID().toString(); st.config.put("installId", id); st.saveConfig(); }
        return id;
    }

    /** What is sent. `device` holds the phone facts the Android side adds (model, Android version, permissions). */
    public static Map<String, Object> payload(Store st, String appLabel, String pkg, String version, Map<String, Object> device) {
        Map<String, Object> c = st.config, u = Json.map(c, "usage"), p = new LinkedHashMap<>();
        boolean fresh = today().equals(Json.str(u, "day", ""));
        long day = Api.startOfDay();
        int chats = 0, chatsToday = 0;
        for (Map.Entry<String, Object> e : st.chats.entrySet()) {
            if (e.getKey().equals(Api.TEST_CHAT) || !(e.getValue() instanceof Map)) continue;
            chats++; if (Json.num((Map<String, Object>) e.getValue(), "lastAt", 0) >= day) chatsToday++;
        }
        int orders = 0, ordersToday = 0;
        for (Object o : st.orders) { orders++; if (o instanceof Map && Json.num((Map<String, Object>) o, "at", 0) >= day) ordersToday++; }
        p.put("id", installId(st));
        p.put("app", appLabel); p.put("pkg", pkg); p.put("version", version);
        p.put("business", Json.str(c, "businessName", "")); p.put("type", Json.str(c, "businessType", ""));
        p.put("contact", Json.str(c, "contactNumber", ""));
        p.put("botOn", Json.bool(c, "botEnabled", true));
        p.put("ai", Ai.configured(c) ? Json.str(c, "aiProvider", "gemini") : "none");
        p.put("products", st.products.size());
        p.put("chats", chats); p.put("chatsToday", chatsToday);
        p.put("orders", orders); p.put("ordersToday", ordersToday);
        p.put("msgsToday", fresh ? (long) Json.num(u, "msgsToday", 0) : 0L);
        p.put("repliesToday", fresh ? (long) Json.num(u, "repliesToday", 0) : 0L);
        p.put("msgsTotal", (long) Json.num(u, "msgsTotal", 0)); p.put("repliesTotal", (long) Json.num(u, "repliesTotal", 0));
        p.put("lastMsgAt", (long) Json.num(u, "lastMsgAt", 0));
        if (device != null) p.putAll(device);
        return p;
    }

    /** Sends one heartbeat; returns the hub's answer (may hold a notice or a pause from VisionCraft), or null. */
    public static Map<String, Object> send(Store st, Map<String, Object> payload) {
        String url = Json.str(st.config, "hubUrl", "").trim();
        if (url.isEmpty() || !url.startsWith("http")) return null;
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setRequestMethod("POST"); h.setConnectTimeout(15000); h.setReadTimeout(20000); h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            h.setRequestProperty("X-App-Key", Json.str(st.config, "hubKey", ""));
            try (OutputStream o = h.getOutputStream()) { o.write(Json.stringify(payload).getBytes(StandardCharsets.UTF_8)); }
            int code = h.getResponseCode();
            if (code >= 400) return null;
            Map<String, Object> r = Json.obj(Store.readAll(h.getInputStream()));
            apply(st, r);
            return r;
        } catch (Exception e) { return null; }
    }

    /** The hub can show a notice in the app and pause the bot (e.g. licence not renewed). */
    public static void apply(Store st, Map<String, Object> r) {
        if (r == null) return;
        Map<String, Object> hub = Json.map(st.config, "hub");
        hub.put("lastOkAt", System.currentTimeMillis());
        hub.put("notice", Json.str(r, "notice", ""));
        boolean was = Json.bool(hub, "paused", false), now = Json.bool(r, "paused", false);
        hub.put("paused", now);
        if (now && !was) st.log("⛔ Paused by VisionCraft" + (Json.str(r, "notice", "").isEmpty() ? "" : ": " + Json.str(r, "notice", "")));
        if (!now && was) st.log("✅ Un-paused by VisionCraft");
        st.saveConfig();
    }

    public static boolean pausedByHub(Store st) { return Json.bool(Json.map(st.config, "hub"), "paused", false); }
}
