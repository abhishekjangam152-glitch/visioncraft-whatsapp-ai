import com.visioncraft.waai.engine.*;
import java.nio.file.*;
import java.util.*;

/** Reads the real SSV price list (character dump) and checks the result against the CSV made on the PC. */
public class PdfTest {
    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        List<Object> raw = Json.arr(new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8"));
        List<PdfImport.Page> pages = new ArrayList<>();
        int no = 0;
        for (Object o : raw) {
            Map<String, Object> m = (Map<String, Object>) o; PdfImport.Page p = new PdfImport.Page(); p.no = ++no;
            p.width = (float) Json.num(m, "w", 595); p.height = (float) Json.num(m, "h", 842);
            for (Object c : Json.list(m, "chars")) { Map<String, Object> x = (Map<String, Object>) c;
                p.chars.add(new PdfImport.Ch(Json.str(x, "t", ""), (float) Json.num(x, "x0", 0), (float) Json.num(x, "x1", 0), (float) Json.num(x, "top", 0), (float) Json.num(x, "bottom", 0))); }
            pages.add(p);
        }
        List<PdfImport.Row> rows = PdfImport.rows(pages);
        Set<Integer> nos = new TreeSet<>(); for (PdfImport.Row r : rows) nos.add(r.no);
        int missing = 0; for (int i = 1; i <= 755; i++) if (!nos.contains(i)) { missing++; if (missing < 10) System.out.println("missing row " + i); }
        System.out.println("rows " + rows.size() + ", missing " + missing + ", with photo area " + rows.stream().filter(r -> r.img != null).count());

        // compare with the CSV built on the PC (codes and prices)
        Map<String, Double> want = new HashMap<>(); Map<String, String> wantName = new HashMap<>();
        for (Object o : Csv.products(new String(Files.readAllBytes(Paths.get(a[1])), "UTF-8"))) { Map<String, Object> p = (Map<String, Object>) o; want.put(Json.str(p, "id", ""), Json.num(p, "price", -1)); wantName.put(Json.str(p, "id", ""), Json.str(p, "name", "")); }
        Store st = new Store(Files.createTempDirectory("pdf").toFile());
        Api api = new Api(st, new Engine(st, new Ai(), null), new Ai());
        List<Object[]> photos = new ArrayList<>();
        Map<String, Object> r1 = api.importPdf(pages, "SSV_Price_List_08_12_2026.pdf", photos);
        System.out.println("first import: " + r1 + ", photos to cut: " + photos.size());
        int same = 0, diff = 0, extra = 0;
        for (Object o : st.products) { Map<String, Object> p = (Map<String, Object>) o; String id = Json.str(p, "id", ""); Double w = want.get(id);
            if (w == null) { extra++; if (extra < 6) System.out.println("  not in PC csv: " + id + " " + Json.str(p, "name", "") + " " + Json.num(p, "price", 0)); }
            else if (Math.abs(w - Json.num(p, "price", 0)) < 0.001) same++; else { diff++; if (diff < 10) System.out.println("  price differs " + id + ": app " + Json.num(p, "price", 0) + " vs PC " + w); } }
        System.out.println("same price as PC: " + same + ", different: " + diff + ", only in app: " + extra + ", PC products: " + want.size());
        Map<String, Object> r2 = api.importPdf(pages, "SSV_Price_List_08_12_2026.pdf", null);
        System.out.println("second import of the same PDF: " + r2);
        boolean ok = missing == 0 && diff == 0 && ((Number) r2.get("added")).intValue() == 0 && ((Number) r2.get("updated")).intValue() == 0;
        // a newer price list: change one price on page 1 → that product's price is updated, nothing new is added
        for (Object o : st.products) { Map<String, Object> p = (Map<String, Object>) o; if (Json.str(p, "id", "").equals("SSV001")) p.put("price", 85.0); }
        Map<String, Object> r3 = api.importPdf(pages, "SSV_Price_List_new.pdf", null);
        System.out.println("import with one changed price: " + r3);
        ok &= ((Number) r3.get("updated")).intValue() == 1 && ((Number) r3.get("added")).intValue() == 0;
        // a simple non-table PDF
        PdfImport.Page lp = new PdfImport.Page(); lp.no = 1; lp.width = 595; lp.height = 842; float y = 50;
        for (String line : new String[]{"Our Rate List", "1. Basmati Rice 5 kg ........ ₹ 650", "2. Toor Dal 1 kg - Rs. 160/-", "Sugar 1kg 48", "Total 858"}) {
            float x = 40; for (char ch : line.toCharArray()) { lp.chars.add(new PdfImport.Ch(String.valueOf(ch), x, x + 5, y, y + 10)); x += 5; } y += 20; }
        List<PdfImport.Row> lr = PdfImport.rows(Collections.singletonList(lp));
        for (PdfImport.Row r : lr) System.out.println("  line product: " + r.name + " | " + r.price);
        ok &= lr.size() == 3;
        System.out.println(ok ? "PDF TEST PASSED" : "PDF TEST FAILED");
        System.exit(ok ? 0 : 1);
    }
}
