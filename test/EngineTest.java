import com.visioncraft.waai.engine.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class EngineTest {
    static Engine e;
    static int fails = 0;
    static String say(String who, String msg) {
        String r = e.handle(who, msg);
        System.out.println("\n👤 " + who + ": " + msg + "\n🤖 " + (r == null ? "(silent)" : r.replace("\n", "\n   ")));
        return r;
    }
    static void check(boolean ok, String what) { System.out.println((ok ? "   ✔ " : "   ✘ FAIL: ") + what); if (!ok) fails++; }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("waai").toFile();
        Store st = new Store(dir);
        String csv = new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8");
        st.products = Csv.products(csv);
        st.config.put("businessName", "Shubh Sanket Vastu");
        Json.map(st.config, "payment").put("enabled", true);
        Json.map(st.config, "payment").put("upiId", "ssv@okicici");
        Json.map(st.config, "payment").put("payeeName", "Shubh Sanket Vastu");
        st.config.put("aiProvider", "gemini"); st.config.put("aiKey", "fake");
        List<String> alerts = new ArrayList<>();
        Ai fake = new Ai() {
            @Override public String chat(Map<String, Object> cfg, String system, List<String[]> h) {
                String last = h.get(h.size() - 1)[1];
                if (last.contains("owner")) return "Sure, our team will call you. [HUMAN]";
                return "AI-REPLY(" + last + ") prompt has " + system.split("\n").length + " lines";
            }
        };
        st.config.put("loopGuard", false);   // the test types faster than any human
        e = new Engine(st, fake, (t, x) -> alerts.add(t + " | " + x));
        System.out.println("products: " + st.products.size() + ", auto keywords filled: " + e.cat.autoKeywords());

        String r;
        r = say("Ravi Kumar", "hi");           check(r.contains("Namaste Ravi") && r.contains("MENU"), "welcome with name");
        r = say("Ravi Kumar", "menu");         check(r.contains("1.*") && r.contains("Remedies"), "category menu");
        r = say("Ravi Kumar", "1");            check(r.contains("📂") && r.contains("Aluminium Moon Helix — from *₹90*"), "category list, same-name items grouped");
        check(e.viewing(st.chat("Ravi Kumar")).contains("SSV001") && e.viewing(st.chat("Ravi Kumar")).size() >= 10, "app knows which products the customer sees");
        List<String> asked = new ArrayList<>();
        e.hasPhoto = id -> id.equals("SSV001") || id.equals("SSV002");
        e.photoRequest = (chat, ids) -> asked.addAll(ids);
        r = say("Ravi Kumar", "photo");        check(r.contains("Sending you the photos") && asked.contains("SSV001") && asked.contains("SSV002") && asked.size() == 2, "PHOTO → owner gets tap-to-send for the 2 products with photos");
        st.config.put("photoBaseUrl", "https://shop.in/p/");
        r = say("Ravi Kumar", "images");       check(r.contains("https://shop.in/p/SSV001.jpg") && r.contains("https://shop.in/p/SSV002.jpg"), "PHOTO → photo links when a photo website is set");
        st.config.put("photoBaseUrl", ""); e.hasPhoto = id -> false;
        r = say("Ravi Kumar", "more");         check(r.contains("page 2"), "next page");
        r = say("Ravi Kumar", "back");         r = say("Ravi Kumar", "1");
        r = say("Ravi Kumar", "1");            check(r.contains("choose an option") && r.contains("*1.* 3\" · 1 Pc — *₹90*"), "options list shows sizes");
        r = say("Ravi Kumar", "back");         check(r.contains("📂"), "back to category list");
        r = say("Ravi Kumar", "back");         check(r.contains("Our products"), "back to menu");
        r = say("Ravi Kumar", "ullu");         check(r.toLowerCase().contains("owl"), "Hindi synonym search (ullu → owl)");
        st.config.put("photoBaseUrl", "https://visionncraftt.com/ssv-photos");
        e.hasPhoto = id -> id.equals("SSV192");
        r = say("Ravi Kumar", "1");            check(r.contains("💰") || r.contains("options"), "pick a result");
        check(r.contains("📷 Photo: https://visionncraftt.com/ssv-photos/SSV192.jpg"), "photo link in product reply");
        if (r.contains("options")) { r = say("Ravi Kumar", "1"); }
        r = say("Ravi Kumar", "2");            check(r.contains("× 2") && r.contains("name"), "quantity starts order");
        r = say("Ravi Kumar", "Ravi Kumar");   check(r.contains("address"), "asks address");
        r = say("Ravi Kumar", "Flat 12, Shanti Nagar, Kalyan West 421301"); check(r.contains("confirm"), "summary");
        r = say("Ravi Kumar", "yes");          check(r.contains("Order placed") && r.contains("ssv@okicici"), "order placed + UPI");
        String oid = r.replaceAll("(?s).*Order #(ORD\\d+).*", "$1");
        r = say("Ravi Kumar", "status");       check(r.contains(oid), "order status");
        String upd = e.setOrderStatus(oid, "Packed"); System.out.println("\n[owner update]\n" + upd); check(upd.contains("Packed") && upd.contains("Timeline"), "status update card");
        check(e.setOrderStatus(oid, "Confirmed") == null, "can't go back from Packed to Confirmed");
        check(e.setOrderStatus(oid, "Packed") == null, "same status twice is ignored");
        check(e.setOrderStatus(oid, "Delivered") != null, "Packed → Delivered allowed");
        check(e.setOrderStatus(oid, "Cancelled") == null && e.setOrderStatus(oid, "Confirmed") == null, "Delivered is final");
        check(Json.list(e.order(oid), "timeline").size() == 3, "timeline has no duplicates");
        r = say("Ravi Kumar", "copper pyramid"); check(r.toLowerCase().contains("pyramid"), "multi-word search");
        r = say("Ravi Kumar", "1");
        r = say("Ravi Kumar", "1");
        r = say("Ravi Kumar", "1");            check(r != null && (r.contains("same address") || r.contains("× 1")), "repeat customer: remembers name/address");
        r = say("Ravi Kumar", "cancel");       check(r.contains("Cancelled"), "cancel flow");
        r = say("Ravi Kumar", "do you deliver to Thane?"); check(r.startsWith("AI-REPLY"), "general question → AI");
        r = say("Ravi Kumar", "I want to talk to the owner please"); check(r != null && !r.contains("[HUMAN]"), "AI hand-off tag stripped");
        r = say("Ravi Kumar", "hello");        check(r == null, "paused after hand-off");
        r = say("Sita", "baat karni hai");     check(r.contains("team"), "hand-off keyword");
        r = say("Mohan", "I want to end my life"); check(r.contains("14416"), "self-harm safety reply");
        check(alerts.stream().anyMatch(x -> x.contains("URGENT")), "owner alerted (urgent)");

        // health camp
        st.config.put("medicalMode", true);
        Map<String, Object> camp = new LinkedHashMap<>();
        camp.put("id", "c1"); camp.put("name", "Free Eye Check-up Camp"); camp.put("date", "2099-12-20"); camp.put("time", "9 am – 2 pm");
        camp.put("venue", "Community Hall, Kalyan"); camp.put("capacity", 100L); camp.put("prefix", "EYE"); camp.put("bring", "old glasses"); camp.put("active", true);
        Json.list(st.health, "camps").add(camp);
        r = say("Asha", "hi");                 check(r.contains("REGISTER"), "welcome mentions camp");
        r = say("Asha", "register");           check(r.contains("Seats left: 100"), "camp details");
        say("Asha", "yes"); say("Asha", "Asha Patil"); say("Asha", "58"); say("Asha", "2"); say("Asha", "Kalyan West");
        r = say("Asha", "blurry vision");      check(r.contains("confirm"), "reg summary");
        r = say("Asha", "yes");                check(r.contains("EYE-001"), "token EYE-001");
        r = say("Asha", "my token");           check(r.contains("EYE-001"), "my token");
        r = say("Asha", "chest pain since morning"); check(r.contains("108"), "emergency reply");

        // no AI configured → polite fallback once, then silence
        st.config.put("aiProvider", "none");
        r = say("Neha", "what are your timings?"); check(r.contains("team will reply"), "fallback without AI");
        r = say("Neha", "hello??");            check(r.contains("Namaste") || r.contains("Welcome"), "greeting still works");
        r = say("Neha", "any discount?");      check(r == null, "no repeated fallback within 10 min");

        // loop brake
        st.config.put("aiProvider", "none"); st.config.put("loopGuard", true);
        e.st.chat("Ravi Kumar").put("pausedUntil", 0L); e.st.chat("Ravi Kumar").put("history", new ArrayList<>());
        int replies = 0; for (int i = 0; i < 8; i++) { String x = e.handle("Ravi Kumar", "📦 *Your order* 🧾 *Order #" + oid + "*"); if (x != null) replies++; }
        check(replies == 4, "loop brake stops the same reply after 4 (" + replies + ")");
        check(alerts.stream().anyMatch(x -> x.contains("Loop stopped")), "owner alerted about the loop");

        st.config.put("businessName", "Vision Craft ");
        r = say("Mona", "hi"); check(r.contains("*Vision Craft*"), "space after business name doesn't break *bold*");
        st.config.put("businessName", "Shubh Sanket Vastu");
        List<Object> qrs = Json.list(st.config, "quickReplies"); Map<String, Object> q1 = new LinkedHashMap<>();
        q1.put("words", "services, service, kya karte ho"); q1.put("reply", "💻 *{business} services*\n1. Websites\n2. Apps"); qrs.add(q1);
        r = say("Om", "Services"); check(r != null && r.contains("*Shubh Sanket Vastu services*"), "quick reply: SERVICES");
        r = say("Om", "what services?"); check(r != null && r.contains("Websites"), "quick reply inside a short question");
        r = say("Om", "kya karte ho aap"); check(r != null && r.contains("Websites"), "quick reply with a phrase");
        r = say("Om", "ullu"); check(r != null && !r.contains("Websites"), "other words still search products");
        qrs.clear();
        // branding: custom texts, bot name, brand kit, branded-APK seed
        Json.map(st.config, "texts").put("fallback", "🙏 Thanks for messaging {business}! We'll get back soon.");
        e.st.chat("Kiran").put("lastFallbackAt", 0L);
        r = say("Kiran", "do you deliver to Thane?"); check(r != null && r.contains("Thanks for messaging Shubh Sanket Vastu"), "custom fallback text with {business}");
        Json.map(st.config, "texts").put("fallback", "");
        e.st.chat("Kiran2");
        r = say("Kiran2", "do you deliver?"); check(r != null && r.contains("team will reply"), "empty custom text → built-in text");
        st.config.put("botName", "Riya");
        check(e.systemPrompt("hello").startsWith("You are Riya, the friendly WhatsApp assistant of \"Shubh Sanket Vastu\""), "bot name in AI prompt");
        Api api = new Api(st, e, fake);
        st.config.put("brandColor", "#7C3AED"); st.config.put("appTitle", "SSV Bot");
        java.nio.file.Files.write(api.logoFile().toPath(), new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3});
        String kit = api.exportBrand();
        check(kit.contains("visioncraft-brand-kit") && kit.contains("#7C3AED") && kit.contains("\"logo\"") && !kit.contains("aiKey"), "brand kit has look + logo, no AI key");
        Store st2 = new Store(Files.createTempDirectory("waai2").toFile());
        Api api2 = new Api(st2, new Engine(st2, fake, null), fake);
        check(api2.importBrand(kit).contains("ok") && "SSV Bot".equals(st2.config.get("appTitle")) && "Riya".equals(st2.config.get("botName")) && api2.logoFile().length() == 7, "brand kit restores look, bot name and logo");
        check(api2.importBrand("{\"app\":\"other\"}").contains("error"), "wrong file refused");
        Store st3 = new Store(Files.createTempDirectory("waai3").toFile());
        Api api3 = new Api(st3, new Engine(st3, fake, null), fake);
        check(api3.seedBrand("{\"businessName\":\"VisionCraft\",\"brandColor\":\"#111827\"}") && "VisionCraft".equals(st3.config.get("businessName")), "branded APK seeds settings on first start");
        st3.config.put("businessName", "Changed by owner");
        check(!api3.seedBrand("{\"businessName\":\"VisionCraft\"}") && "Changed by owner".equals(st3.config.get("businessName")), "seed never overwrites the owner's later changes");

        st.saveAll();
        System.out.println("\nsaved files: " + Arrays.toString(dir.list()));
        System.out.println("orders.json ok: " + Json.arr(Store.readText(new File(dir, "orders.json"))).size());
        System.out.println(fails == 0 ? "\nALL CHECKS PASSED" : "\n" + fails + " CHECK(S) FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
