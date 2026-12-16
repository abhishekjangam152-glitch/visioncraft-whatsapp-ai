import com.sun.net.httpserver.*;
import com.visioncraft.waai.engine.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Serves the control panel with a bridge backed by the real engine (for browser tests). */
public class PanelServer {
    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("panel").toFile();
        Store st = new Store(dir);
        Ai ai = new Ai() { @Override public String chat(Map<String,Object> c, String s, List<String[]> h) { return "🙏 (AI) Thank you! We deliver across Kalyan & Thane."; }
                           @Override public List<String> models(Map<String,Object> c) { return Arrays.asList("gemini-3.5-flash-lite","gemini-3.6-flash"); } };
        Engine en = new Engine(st, ai, (t, x) -> System.out.println("ALERT " + t));
        Api api = new Api(st, en, ai);
        // demo data
        api.importProductsCsv(new String(Files.readAllBytes(Paths.get(a[0])), StandardCharsets.UTF_8));
        st.config.put("businessName", "Shubh Sanket Vastu"); st.config.put("aiKey", "x");
        Json.map(st.config, "payment").put("enabled", true); Json.map(st.config, "payment").put("upiId", "ssv@okicici");
        for (String m : new String[]{"hi", "ullu", "1", "2", "Ravi Kumar", "Flat 12, Shanti Nagar, Kalyan 421301", "yes"}) en.handle("Ravi Kumar", m);
        en.handle("Sneha Joshi", "do you deliver to thane?"); en.handle("Sneha Joshi", "menu"); en.handle("Sneha Joshi", "1"); en.handle("+91 98200 11223", "menu");
        HttpServer s = HttpServer.create(new InetSocketAddress(8765), 0);
        s.createContext("/", ex -> {
            String p = ex.getRequestURI().getPath(); byte[] out; String type = "text/html; charset=utf-8";
            if (p.startsWith("/call/")) {
                String m = p.substring(6);
                List<Object> args = Json.arr(Store.readAll(ex.getRequestBody()));
                String r;
                try { r = dispatch(api, m, args); } catch (Exception e) { e.printStackTrace(); r = "ERR " + e; }
                out = (r == null ? "" : r).getBytes(StandardCharsets.UTF_8); type = "text/plain; charset=utf-8";
            } else out = Files.readAllBytes(Paths.get(a[1]));
            ex.getResponseHeaders().set("Content-Type", type); ex.sendResponseHeaders(200, out.length); ex.getResponseBody().write(out); ex.close();
        });
        s.start(); System.out.println("panel on 8765");
    }
    static String s(List<Object> a, int i) { return String.valueOf(a.get(i)); }
    static String dispatch(Api api, String m, List<Object> a) {
        Map<String,Object> perm = new LinkedHashMap<>(); perm.put("listener", true); perm.put("battery", false); perm.put("alerts", true);
        switch (m) {
            case "getState": return api.getState(perm, "1.0");
            case "getChats": return api.getChats();
            case "getChat": return api.getChat(s(a,0));
            case "getOrders": return api.getOrders();
            case "getProducts": return api.getProducts();
            case "getHealth": return api.getHealth();
            case "saveConfig": api.saveConfig(s(a,0)); return "ok";
            case "setBotEnabled": api.setBotEnabled((Boolean) a.get(0)); return "ok";
            case "setChatPaused": api.setChatPaused(s(a,0), (Boolean) a.get(1)); return "ok";
            case "setOrderStatus": { String r = api.setOrderStatus(s(a,0), s(a,1)); System.out.println("SEND " + r); return r.contains("error") ? r : "{\"sent\":true}"; }
            case "setPayment": api.setPayment(s(a,0), s(a,1)); return "ok";
            case "searchTest": return api.searchTest(s(a,0));
            case "autoKeywords": return String.valueOf(api.autoKeywords());
            case "toggleProduct": api.toggleProduct(s(a,0)); return "ok";
            case "saveCamp": api.saveCamp(s(a,0)); return "ok";
            case "deleteCamp": api.deleteCamp(s(a,0)); return "ok";
            case "setRegStatus": api.setRegStatus(s(a,0), s(a,1), s(a,2)); return "ok";
            case "testMessage": { String r = api.testMessage(s(a,0)); Map<String,Object> o = new LinkedHashMap<>(); o.put("reply", r); return "EV:test:" + Json.stringify(o); }
            case "loadModels": return "EV:models:" + api.loadModels();
            case "testAi": return "EV:aitest:" + api.testAi();
            case "resetTest": api.resetTest(); return "ok";
            case "exportCsv": return "EV:export:{\"name\":\"" + s(a,0) + ".csv\"}";
            case "importPdf": return "EV:pdf:{\"results\":[{\"file\":\"SSV_Price_List.pdf\",\"rows\":755,\"added\":855,\"updated\":0,\"skipped\":5,\"photos\":812},{\"file\":\"New_Arrivals.pdf\",\"rows\":40,\"added\":12,\"updated\":3,\"skipped\":25,\"photos\":0},{\"file\":\"scan.pdf\",\"error\":\"Encrypted PDF\"}],\"photos\":812}";
            case "getPhotos": return "{\"SSV001\":\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='10' height='10'%3E%3Crect width='10' height='10' fill='%230b5d4e'/%3E%3C/svg%3E\",\"SSV002\":\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='10' height='10'%3E%3Crect width='10' height='10' fill='%23fbbf24'/%3E%3C/svg%3E\"}";
            case "saveProduct": return api.saveProduct(s(a,0));
            case "deleteProduct": api.deleteProduct(s(a,0)); return "ok";
            case "sendPhotos": System.out.println("SHARE PHOTOS " + s(a,0)); return "{\"ok\":true}";
            case "sendPhoto": System.out.println("SHARE PHOTO " + s(a,0)); return "{\"ok\":true}";
            case "pickLogo": { try { Files.copy(Paths.get("/tmp/testlogo.png"), api.logoFile().toPath(), StandardCopyOption.REPLACE_EXISTING); } catch (Exception e) { return "EV:logo:{\"ok\":false}"; } return "EV:logo:{\"ok\":true}"; }
            case "removeLogo": api.logoFile().delete(); return "ok";
            case "exportBrand": System.out.println("BRANDKIT " + api.exportBrand().replaceAll("\"logo\":\"[^\"]+\"", "\"logo\":\"…\"")); return "EV:export:{\"name\":\"brand-kit.json\"}";
            case "importBrand": return "EV:brand:" + api.importBrand("{\"app\":\"visioncraft-brand-kit\",\"config\":{\"businessName\":\"VisionCraft\",\"appTitle\":\"VisionCraft Studio\",\"brandColor\":\"#1D4ED8\",\"accentColor\":\"#F97316\",\"botName\":\"Vicky\"}}");
            default: return "ok";
        }
    }
}
