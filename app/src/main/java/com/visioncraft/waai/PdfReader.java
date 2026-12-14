package com.visioncraft.waai;

import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import com.visioncraft.waai.engine.Json;
import com.visioncraft.waai.engine.PdfImport;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads price-list PDFs on the phone: text positions with PdfBox, product photos cut from the page with PdfRenderer. */
final class PdfReader {
    private static boolean ready;

    /** Collects every character with its position, page by page. */
    static final class Collector extends PDFTextStripper {
        final List<PdfImport.Page> pages = new ArrayList<>();
        PdfImport.Page cur;
        Collector() throws IOException { setSortByPosition(true); }
        @Override protected void startPage(PDPage page) throws IOException {
            cur = new PdfImport.Page(); cur.no = getCurrentPageNo();
            PDRectangle r = page.getMediaBox(); cur.width = r.getWidth(); cur.height = r.getHeight();
            pages.add(cur);
            super.startPage(page);
        }
        @Override protected void writeString(String text, List<TextPosition> tps) throws IOException {
            for (TextPosition tp : tps) {
                float x = tp.getXDirAdj(), y = tp.getYDirAdj(), w = tp.getWidthDirAdj(), h = Math.max(tp.getHeightDir(), 4f);
                cur.chars.add(new PdfImport.Ch(tp.getUnicode(), x, x + w, y - h, y));
            }
        }
    }

    static String name(MainActivity a, Uri u) {
        try (Cursor c = a.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {}
        return "price-list.pdf";
    }

    static void importAll(MainActivity a, List<Uri> uris) {
        Core core = Core.get(a);
        if (!ready) { PDFBoxResourceLoader.init(a.getApplicationContext()); ready = true; }
        List<Object> results = new ArrayList<>(); int photosCut = 0;
        for (int f = 0; f < uris.size(); f++) {
            Uri u = uris.get(f); String file = name(a, u);
            Map<String, Object> prog = new LinkedHashMap<>(); prog.put("file", file); prog.put("n", f + 1); prog.put("of", uris.size());
            a.event("pdfProgress", Json.stringify(prog));
            try {
                List<PdfImport.Page> pages;
                try (InputStream in = a.getContentResolver().openInputStream(u); PDDocument doc = PDDocument.load(in)) {
                    Collector c = new Collector(); c.getText(doc); pages = c.pages;
                }
                List<Object[]> photos = new ArrayList<>();
                Map<String, Object> r = core.api.importPdf(pages, file, photos);
                r.put("photos", cutPhotos(a, u, photos));
                photosCut += ((Number) r.get("photos")).intValue();
                results.add(r);
            } catch (Throwable t) {
                Map<String, Object> r = new LinkedHashMap<>(); r.put("file", file); r.put("error", t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                results.add(r);
            }
        }
        Map<String, Object> done = new LinkedHashMap<>(); done.put("results", results); done.put("photos", photosCut);
        a.event("pdf", Json.stringify(done));
    }

    /** Cuts each new product's photo out of its row on the page. Products that already have a photo keep it. */
    static int cutPhotos(MainActivity a, Uri u, List<Object[]> jobs) {
        if (jobs.isEmpty()) return 0;
        int n = 0;
        try (ParcelFileDescriptor fd = a.getContentResolver().openFileDescriptor(u, "r"); PdfRenderer pr = new PdfRenderer(fd)) {
            int curPage = -1; Bitmap page = null; float scale = 2f;
            for (Object[] j : jobs) {
                String code = (String) j[0]; int pno = (Integer) j[1] - 1;
                File dest = a.photoFile(code);
                if (dest.exists() || pno < 0 || pno >= pr.getPageCount()) continue;
                if (pno != curPage) {
                    if (page != null) page.recycle();
                    try (PdfRenderer.Page p = pr.openPage(pno)) {
                        page = Bitmap.createBitmap(Math.round(p.getWidth() * scale), Math.round(p.getHeight() * scale), Bitmap.Config.ARGB_8888);
                        page.eraseColor(Color.WHITE);
                        Matrix m = new Matrix(); m.setScale(scale, scale);
                        p.render(page, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    }
                    curPage = pno;
                }
                int x0 = clamp((float) j[2] * scale, page.getWidth()), y0 = clamp((float) j[3] * scale, page.getHeight());
                int x1 = clamp((float) j[4] * scale, page.getWidth()), y1 = clamp((float) j[5] * scale, page.getHeight());
                if (x1 - x0 < 20 || y1 - y0 < 20) continue;
                try {
                    Bitmap cell = Bitmap.createBitmap(page, x0, y0, x1 - x0, y1 - y0);
                    Bitmap photo = trim(cell);
                    if (photo != null) { MainActivity.saveBitmap(photo, dest); n++; }
                } catch (Throwable one) { /* skip this one photo */ }
            }
            if (page != null) page.recycle();
        } catch (Throwable t) {
            Core.get(a).st.log("⚠️ Photos from PDF stopped after " + n + ": " + t.getClass().getSimpleName() + " " + t.getMessage());
        }
        Core.get(a).st.log("🖼️ " + n + " photos cut from the PDF (" + jobs.size() + " new products)");
        return n;
    }
    static int clamp(float v, int max) { return Math.max(0, Math.min(max, Math.round(v))); }

    /** Drop table lines at the edges and the white margin around the picture. Returns null for an empty cell. */
    static Bitmap trim(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h]; b.getPixels(px, 0, w, 0, 0, w, h);
        boolean[] dark = new boolean[w * h];
        for (int i = 0; i < px.length; i++) { int c = px[i]; int l = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100; dark[i] = l < 235; }
        // rows / columns that are almost fully dark are table lines (or the coloured name column) — ignore them
        boolean[] lineRow = new boolean[h], lineCol = new boolean[w];
        for (int y = 0; y < h; y++) { int c = 0; for (int x = 0; x < w; x++) if (dark[y * w + x]) c++; lineRow[y] = c > w * 0.93; }
        for (int x = 0; x < w; x++) { int c = 0; for (int y = 0; y < h; y++) if (dark[y * w + x]) c++; lineCol[x] = c > h * 0.93; }
        int top = -1, bot = -1, left = -1, right = -1;
        for (int y = 0; y < h; y++) { if (lineRow[y]) continue; int c = 0; for (int x = 0; x < w; x++) if (!lineCol[x] && dark[y * w + x]) c++; if (c > 2) { if (top < 0) top = y; bot = y; } }
        for (int x = 0; x < w; x++) { if (lineCol[x]) continue; int c = 0; for (int y = 0; y < h; y++) if (!lineRow[y] && dark[y * w + x]) c++; if (c > 2) { if (left < 0) left = x; right = x; } }
        if (top < 0 || left < 0 || bot - top < 20 || right - left < 20) return null;
        int p = 6;
        left = Math.max(0, left - p); top = Math.max(0, top - p); right = Math.min(w - 1, right + p); bot = Math.min(h - 1, bot + p);
        Bitmap out = Bitmap.createBitmap(b, left, top, right - left + 1, bot - top + 1);
        // whiten any table line that is still inside
        Bitmap m = out.copy(Bitmap.Config.ARGB_8888, true);
        for (int y = top; y <= bot; y++) if (lineRow[y]) for (int x = 0; x < m.getWidth(); x++) m.setPixel(x, y - top, Color.WHITE);
        for (int x = left; x <= right; x++) if (lineCol[x]) for (int y = 0; y < m.getHeight(); y++) m.setPixel(x - left, y, Color.WHITE);
        return m;
    }
}
