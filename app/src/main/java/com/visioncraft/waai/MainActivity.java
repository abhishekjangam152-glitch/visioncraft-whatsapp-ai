package com.visioncraft.waai;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.widget.Toast;

import com.visioncraft.waai.engine.Api;
import com.visioncraft.waai.engine.Json;
import com.visioncraft.waai.engine.Store;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.provider.MediaStore;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int PICK_CSV = 1, SAVE_FILE = 2, PICK_BACKUP = 3, PICK_PHOTO = 4, PICK_ZIP = 5, PICK_PDF = 6, PICK_LOGO = 7, PICK_BRAND = 8;
    private String pendingPhotoId;
    private boolean pendingZip;
    private WebView web;
    private Core core;
    private String pendingExport, pendingExportName;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        core = Core.get(this);
        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        web.setWebViewClient(new WebViewClient() {
            /** Product photos are served by the app itself: https://waai-photo.local/<file>.jpg */
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!"waai-photo.local".equals(u.getHost())) return null;
                String name = u.getLastPathSegment();
                File f = name == null || name.contains("..") || name.contains("/") ? null : new File(PhotoProvider.dir(MainActivity.this), name);
                Map<String, String> h = new HashMap<>(); h.put("Cache-Control", "no-cache"); h.put("Access-Control-Allow-Origin", "*");
                try {
                    if (f != null && f.exists()) return new WebResourceResponse(name.endsWith(".png") ? "image/png" : "image/jpeg", null, 200, "OK", h, new java.io.FileInputStream(f));
                } catch (Exception ignored) {}
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", h, new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/ui/index.html");
        setContentView(web);
        applyBarColor(Json.str(core.st.config, "brandColor", ""));
        handleIntent(getIntent());
        core.beatSoon();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handleIntent(i); }
    /** Tapped a "wants photos" notification: open WhatsApp's share screen with those photos. */
    private void handleIntent(Intent i) {
        if (i == null || i.getStringExtra("sendPhotos") == null) return;
        String ids = i.getStringExtra("sendPhotos"), chat = i.getStringExtra("chat");
        i.removeExtra("sendPhotos");
        if (chat != null) Toast.makeText(this, "Choose " + chat + "'s chat and tap send", Toast.LENGTH_LONG).show();
        web.postDelayed(() -> new Bridge().sendPhotos(ids), 600);
    }
    @Override protected void onResume() { super.onResume(); event("refresh", "{}"); }
    @Override public void onBackPressed() {
        web.evaluateJavascript("(window.goBack && window.goBack()) || false", v -> { if (!"true".equals(v)) exitApp(); });
    }
    private void exitApp() { super.onBackPressed(); }

    /** Send an event to the page: window.onNative(name, jsonString) */
    void event(String name, String json) {
        if (web == null) return;
        web.post(() -> web.evaluateJavascript("window.onNative && window.onNative(" + Json.stringify(name) + "," + Json.stringify(json) + ")", null));
    }
    private Map<String, Object> one(String k, Object v) { Map<String, Object> m = new LinkedHashMap<>(); m.put(k, v); return m; }

    boolean listenerOn() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(new ComponentName(this, BotService.class).flattenToString());
    }
    boolean batteryOk() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }
    boolean alertsOk() {
        if (Build.VERSION.SDK_INT >= 33) return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }
    String label() { return core.api.appLabel; }
    /** Status bar in the brand colour (white icons on dark colours, dark icons on light ones). */
    void applyBarColor(String hex) {
        runOnUiThread(() -> {
            try {
                int c = android.graphics.Color.parseColor(hex.trim());
                getWindow().setStatusBarColor(c);
                double lum = (0.299 * android.graphics.Color.red(c) + 0.587 * android.graphics.Color.green(c) + 0.114 * android.graphics.Color.blue(c)) / 255;
                int f = getWindow().getDecorView().getSystemUiVisibility();
                getWindow().getDecorView().setSystemUiVisibility(lum > 0.7 ? f | android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : f & ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                setTaskDescription(new android.app.ActivityManager.TaskDescription(label(), null, c));
            } catch (Exception ignored) { }
        });
    }
    /** Logo: keep transparency, max 512 px, saved as PNG. */
    boolean saveLogo(byte[] bytes) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            if (o.outWidth <= 0) return false;
            int sample = 1; while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 512) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options(); o2.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o2);
            if (b == null) return false;
            float sc = Math.min(1f, 512f / Math.max(b.getWidth(), b.getHeight()));
            Bitmap out = sc < 1f ? Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * sc), Math.round(b.getHeight() * sc), true) : b;
            try (FileOutputStream f = new FileOutputStream(core.api.logoFile())) { out.compress(Bitmap.CompressFormat.PNG, 100, f); }
            return true;
        } catch (Throwable t) { return false; }
    }
    String version() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "1.0"; } }

    // ---------- photos ----------
    static String safe(String id) { return com.visioncraft.waai.engine.Engine.safeId(id); }
    File photoFile(String id) { return new File(PhotoProvider.dir(this), safe(id) + ".jpg"); }
    File cameraFile() { return new File(PhotoProvider.dir(this), "_camera.jpg"); }

    /** Shrink to max 1080 px, fix camera rotation, save as JPEG. */
    static boolean savePhoto(byte[] bytes, File dest) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            if (o.outWidth <= 0) return false;
            int sample = 1; while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 1080) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options(); o2.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o2);
            if (b == null) return false;
            int rot = 0;
            try {
                int or = new ExifInterface(new ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                rot = or == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : or == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : or == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            } catch (Exception ignored) {}
            float scale = Math.min(1f, 1080f / Math.max(b.getWidth(), b.getHeight()));
            Matrix m = new Matrix(); m.postScale(scale, scale); if (rot != 0) m.postRotate(rot);
            Bitmap out = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            try (FileOutputStream f = new FileOutputStream(dest)) { out.compress(Bitmap.CompressFormat.JPEG, 85, f); }
            return true;
        } catch (Throwable t) { return false; }
    }
    /** Save a bitmap (max 900 px) as JPEG. */
    static void saveBitmap(Bitmap b, File dest) throws java.io.IOException {
        float sc = Math.min(1f, 900f / Math.max(b.getWidth(), b.getHeight()));
        Bitmap out = sc < 1f ? Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * sc), Math.round(b.getHeight() * sc), true) : b;
        try (FileOutputStream f = new FileOutputStream(dest)) { out.compress(Bitmap.CompressFormat.JPEG, 85, f); }
    }
    static byte[] readBytes(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_PHOTO) {
            final String id = pendingPhotoId; pendingPhotoId = null;
            if (res != RESULT_OK || id == null) return;
            final Uri picked = data == null ? null : data.getData();
            new Thread(() -> {
                boolean ok = false;
                try {
                    byte[] bytes;
                    if (picked != null) { try (InputStream in = getContentResolver().openInputStream(picked)) { bytes = readBytes(in); } }
                    else { File cf = cameraFile(); try (InputStream in = new java.io.FileInputStream(cf)) { bytes = readBytes(in); } cf.delete(); }
                    ok = savePhoto(bytes, photoFile(id));
                } catch (Exception ignored) {}
                Map<String, Object> r = one("id", id); r.put("ok", ok);
                event("photo", Json.stringify(r));
            }).start();
            return;
        }
        if (req == PICK_LOGO) {
            if (res != RESULT_OK || data == null || data.getData() == null) return;
            final Uri picked = data.getData();
            new Thread(() -> {
                boolean ok = false;
                try (InputStream in = getContentResolver().openInputStream(picked)) { ok = saveLogo(readBytes(in)); } catch (Exception ignored) {}
                event("logo", Json.stringify(one("ok", ok)));
            }).start();
            return;
        }
        if (req == PICK_PDF) {
            if (res != RESULT_OK || data == null) return;
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            else if (data.getData() != null) uris.add(data.getData());
            new Thread(() -> PdfReader.importAll(this, uris)).start();
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) { pendingExport = null; return; }
        Uri uri = data.getData();
        if (req == PICK_ZIP) {
            new Thread(() -> {
                int added = 0, skipped = 0;
                Map<String, String> ids = new HashMap<>();
                for (Object o : core.st.products) { String pid = Json.str((Map<String, Object>) o, "id", ""); ids.put(safe(pid).toLowerCase(Locale.ROOT), pid); }
                try (ZipInputStream z = new ZipInputStream(getContentResolver().openInputStream(uri))) {
                    ZipEntry e;
                    while ((e = z.getNextEntry()) != null) {
                        String n = e.getName(); n = n.substring(n.lastIndexOf('/') + 1);
                        if (e.isDirectory() || n.startsWith(".") || !n.toLowerCase(Locale.ROOT).matches(".*\\.(jpe?g|png|webp)$")) continue;
                        String base = n.substring(0, n.lastIndexOf('.'));
                        String pid = ids.get(safe(base).toLowerCase(Locale.ROOT));
                        if (pid == null) { skipped++; continue; }
                        if (savePhoto(readBytes(z), photoFile(pid))) added++; else skipped++;
                        if (added % 50 == 0) event("photosProgress", Json.stringify(one("count", added)));
                    }
                    Map<String, Object> r = one("count", added); r.put("skipped", skipped);
                    event("photos", Json.stringify(r));
                } catch (Exception ex) { event("photos", Json.stringify(one("error", String.valueOf(ex.getMessage())))); }
            }).start();
            return;
        }
        new Thread(() -> {
            try {
                if (req == PICK_BRAND) {
                    String text;
                    try (InputStream in = getContentResolver().openInputStream(uri)) { text = Store.readAll(in); }
                    String r = core.api.importBrand(text);
                    applyBarColor(Json.str(core.st.config, "brandColor", ""));
                    event("brand", r);
                } else if (req == PICK_CSV || req == PICK_BACKUP) {
                    String text;
                    try (InputStream in = getContentResolver().openInputStream(uri)) { text = Store.readAll(in); }
                    if (req == PICK_CSV) event("import", core.api.importProductsCsv(text));
                    else event("import", core.api.importBackup(text));
                } else if (req == SAVE_FILE && pendingZip) {
                    pendingZip = false; int n = 0;
                    try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(getContentResolver().openOutputStream(uri, "wt"))) {
                        File[] fs = PhotoProvider.dir(this).listFiles();
                        if (fs != null) for (File f : fs) {
                            if (!f.getName().endsWith(".jpg") || f.getName().startsWith("_")) continue;
                            z.putNextEntry(new java.util.zip.ZipEntry(f.getName()));
                            try (InputStream in = new java.io.FileInputStream(f)) { z.write(readBytes(in)); }
                            z.closeEntry(); n++;
                        }
                    }
                    event("export", Json.stringify(one("name", "product-photos.zip (" + n + " photos)")));
                } else if (req == SAVE_FILE && pendingExport != null) {
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) { out.write(pendingExport.getBytes(StandardCharsets.UTF_8)); }
                    event("export", Json.stringify(one("name", pendingExportName)));
                    pendingExport = null;
                }
            } catch (Exception e) { event(req == SAVE_FILE ? "export" : "import", Json.stringify(one("error", String.valueOf(e.getMessage())))); }
        }).start();
    }
    private void saveAs(String name, String mime, String content) {
        pendingExport = content; pendingExportName = name;
        runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(i, SAVE_FILE);
        });
    }

    /** Methods the control panel (assets/ui/index.html) calls as window.Android.xxx() */
    class Bridge {
        final Api api = core.api;
        @JavascriptInterface public String getPhotos() {
            Map<String, Object> m = new LinkedHashMap<>();
            File[] fs = PhotoProvider.dir(MainActivity.this).listFiles();
            if (fs != null) for (File f : fs) { String n = f.getName(); if (n.endsWith(".jpg") && !n.startsWith("_")) m.put(n.substring(0, n.length() - 4), "https://waai-photo.local/" + n + "?v=" + f.lastModified()); }
            return Json.stringify(m);
        }
        @JavascriptInterface public void pickPhoto(String id) {
            pendingPhotoId = id;
            runOnUiThread(() -> {
                Intent gallery = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                Intent chooser = Intent.createChooser(gallery, "Product photo");
                try {
                    File cf = cameraFile(); cf.delete(); cf.createNewFile();
                    Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, PhotoProvider.uri(cf.getName()))
                        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    cam.setClipData(ClipData.newRawUri("photo", PhotoProvider.uri(cf.getName())));
                    if (cam.resolveActivity(getPackageManager()) != null) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
                } catch (Exception ignored) {}
                startActivityForResult(chooser, PICK_PHOTO);
            });
        }
        @JavascriptInterface public void removePhoto(String id) { photoFile(id).delete(); }
        // ---------- branding ----------
        @JavascriptInterface public void pickLogo() {
            runOnUiThread(() -> startActivityForResult(Intent.createChooser(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), "Choose your logo"), PICK_LOGO));
        }
        @JavascriptInterface public void removeLogo() { core.api.logoFile().delete(); }
        @JavascriptInterface public void setBarColor(String hex) { applyBarColor(hex); }
        @JavascriptInterface public void exportBrand() {
            String n = Json.str(core.st.config, "businessName", "brand").replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-|-$", "");
            saveAs((n.isEmpty() ? "brand" : n) + "-brand-kit.json", "application/json", api.exportBrand());
        }
        @JavascriptInterface public void importBrand() {
            runOnUiThread(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_BRAND));
        }
        /** All product photos in one ZIP (SSV001.jpg …) to upload to a website folder. */
        @JavascriptInterface public void exportPhotosZip() {
            pendingZip = true; pendingExportName = "product-photos.zip";
            runOnUiThread(() -> startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, "product-photos.zip"), SAVE_FILE));
        }
        @JavascriptInterface public void importPdf() {
            runOnUiThread(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/pdf").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK_PDF));
        }
        @JavascriptInterface public void importPhotosZip() {
            runOnUiThread(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"}), PICK_ZIP));
        }
        /** Opens WhatsApp's share screen with the product photo and its name + price as the caption. */
        @JavascriptInterface public String sendPhoto(String id) {
            File f = photoFile(id);
            if (!f.exists()) return "{\"error\":\"This product has no photo yet\"}";
            Map<String, Object> p = core.en.cat.byId(id);
            String cap = p == null ? "" : "*" + Json.str(p, "name", "") + "*\n💰 " + Json.str(core.st.config, "currency", "₹") + String.format(Locale.ENGLISH, "%,.0f", Json.num(p, "price", 0)) + (Json.str(p, "unit", "").isEmpty() ? "" : " · " + Json.str(p, "unit", ""));
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, PhotoProvider.uri(f.getName()))
                    .putExtra(Intent.EXTRA_TEXT, cap).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newRawUri("photo", PhotoProvider.uri(f.getName())));
                String pkg = installed("com.whatsapp.w4b") ? "com.whatsapp.w4b" : installed("com.whatsapp") ? "com.whatsapp" : null;
                if (pkg != null) i.setPackage(pkg);
                try { startActivity(pkg != null ? i : Intent.createChooser(i, "Send photo")); } catch (Exception e) { startActivity(Intent.createChooser(i.setPackage(null), "Send photo")); }
            });
            return "{\"ok\":true}";
        }
        /** Several product photos at once: WhatsApp opens once, pick the customer, send all. */
        @JavascriptInterface public String sendPhotos(String idsJson) {
            ArrayList<Uri> uris = new ArrayList<>(); StringBuilder cap = new StringBuilder();
            String cur = Json.str(core.st.config, "currency", "₹");
            for (Object o : Json.arr(idsJson)) {
                String id = String.valueOf(o); File f = photoFile(id);
                if (!f.exists() || uris.size() >= 30) continue;
                uris.add(PhotoProvider.uri(f.getName()));
                Map<String, Object> p = core.en.cat.byId(id);
                if (p != null) cap.append(uris.size()).append(". ").append(Json.str(p, "name", "")).append(" — ").append(cur).append(String.format(Locale.ENGLISH, "%,.0f", Json.num(p, "price", 0)))
                    .append(Json.str(p, "unit", "").isEmpty() ? "" : " (" + Json.str(p, "unit", "") + ")").append("\n");
            }
            if (uris.isEmpty()) return "{\"error\":\"None of these products has a photo yet\"}";
            if (uris.size() == 1) return sendPhoto(Json.arr(idsJson).isEmpty() ? "" : firstWithPhoto(idsJson));
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    .putExtra(Intent.EXTRA_TEXT, cap.toString().trim()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ClipData clip = ClipData.newRawUri("photos", uris.get(0)); for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
                i.setClipData(clip);
                String pkg = installed("com.whatsapp.w4b") ? "com.whatsapp.w4b" : installed("com.whatsapp") ? "com.whatsapp" : null;
                if (pkg != null) i.setPackage(pkg);
                try { startActivity(pkg != null ? i : Intent.createChooser(i, "Send photos")); } catch (Exception e) { startActivity(Intent.createChooser(i.setPackage(null), "Send photos")); }
            });
            return "{\"ok\":true,\"count\":" + uris.size() + "}";
        }
        String firstWithPhoto(String idsJson) { for (Object o : Json.arr(idsJson)) if (photoFile(String.valueOf(o)).exists()) return String.valueOf(o); return ""; }
        @JavascriptInterface public String saveProduct(String j) {
            String r = api.saveProduct(j);
            Map<String, Object> np = Json.obj(j); String oldId = Json.str(np, "oldId", ""), id = Json.str(np, "id", "");
            if (!oldId.isEmpty() && !oldId.equals(id) && !r.contains("error")) { File f = photoFile(oldId); if (f.exists()) f.renameTo(photoFile(id)); }
            return r;
        }
        @JavascriptInterface public void deleteProduct(String id) { api.deleteProduct(id); photoFile(id).delete(); }
        @JavascriptInterface public String getState() {
            Map<String, Object> perm = new LinkedHashMap<>();
            perm.put("listener", listenerOn()); perm.put("battery", batteryOk()); perm.put("alerts", alertsOk()); perm.put("autosend", AutoSendService.enabled(MainActivity.this));
            return api.getState(perm, version());
        }
        @JavascriptInterface public String getChats() { return api.getChats(); }
        @JavascriptInterface public String getChat(String k) { return api.getChat(k); }
        @JavascriptInterface public String getOrders() { return api.getOrders(); }
        @JavascriptInterface public String getProducts() { return api.getProducts(); }
        @JavascriptInterface public String getHealth() { return api.getHealth(); }
        @JavascriptInterface public void saveConfig(String j) { api.saveConfig(j); applyBarColor(Json.str(core.st.config, "brandColor", "")); }
        @JavascriptInterface public void setBotEnabled(boolean on) { api.setBotEnabled(on); }
        @JavascriptInterface public void setChatPaused(String k, boolean p) { api.setChatPaused(k, p); }
        @JavascriptInterface public String setOrderStatus(String id, String status, boolean notify) {
            Map<String, Object> r = Json.obj(api.setOrderStatus(id, status));
            Map<String, Object> out = new LinkedHashMap<>();
            if (r.containsKey("error")) { out.put("error", r.get("error")); return Json.stringify(out); }
            String msg = Json.str(r, "msg", null), chat = Json.str(r, "chat", null);
            if (notify && msg != null && chat != null) {
                if (BotService.sendTo(chat, msg)) out.put("sent", true);
                else {
                    runOnUiThread(() -> {
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("Order update", msg));
                    });
                    out.put("copied", true);
                }
            }
            return Json.stringify(out);
        }
        @JavascriptInterface public void setPayment(String id, String s) { api.setPayment(id, s); }
        @JavascriptInterface public String searchTest(String q) { return api.searchTest(q); }
        @JavascriptInterface public int autoKeywords() { return api.autoKeywords(); }
        @JavascriptInterface public void clearProducts() { api.clearProducts(); }
        @JavascriptInterface public void toggleProduct(String id) { api.toggleProduct(id); }
        @JavascriptInterface public void saveCamp(String j) { api.saveCamp(j); }
        @JavascriptInterface public void deleteCamp(String id) { api.deleteCamp(id); }
        @JavascriptInterface public void setRegStatus(String t, String c, String s) { api.setRegStatus(t, c, s); }
        @JavascriptInterface public void resetTest() { api.resetTest(); }
        @JavascriptInterface public void testMessage(String t) {
            new Thread(() -> event("test", Json.stringify(one("reply", api.testMessage(t))))).start();
        }
        @JavascriptInterface public void loadModels() { new Thread(() -> event("models", api.loadModels())).start(); }
        @JavascriptInterface public void testAi() { new Thread(() -> event("aitest", api.testAi())).start(); }
        @JavascriptInterface public void importProducts() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/csv", "text/comma-separated-values", "text/plain", "application/vnd.ms-excel", "application/octet-stream"});
                startActivityForResult(i, PICK_CSV);
            });
        }
        @JavascriptInterface public void exportCsv(String kind) {
            String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(new Date());
            String name = kind.equals("template") ? "products-template.csv" : kind + "-" + day + ".csv";
            saveAs(name, "text/csv", api.exportCsv(kind));
        }
        @JavascriptInterface public void exportBackup() {
            saveAs("whatsapp-ai-backup-" + new SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(new Date()) + ".json", "application/json", api.exportBackup());
        }
        @JavascriptInterface public void importBackup() {
            runOnUiThread(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_BACKUP));
        }
        @JavascriptInterface public void openNotificationAccess() {
            runOnUiThread(() -> {
                Toast.makeText(MainActivity.this, "Find \"" + label() + "\" and turn it ON", Toast.LENGTH_LONG).show();
                try { startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            });
        }
        @JavascriptInterface public void openBatterySettings() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                }
            });
        }
        @JavascriptInterface public void askAlertPermission() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
                else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            });
        }
        @JavascriptInterface public void openAccessibility() {
            runOnUiThread(() -> {
                Toast.makeText(MainActivity.this, "Open \"Installed apps\" → " + label() + " → turn ON", Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            });
        }
        @JavascriptInterface public void openAppInfo() {
            runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        }
    }
    static String installedPkg(android.content.Context c) {
        for (String p : new String[]{"com.whatsapp.w4b", "com.whatsapp"}) { try { c.getPackageManager().getPackageInfo(p, 0); return p; } catch (Exception ignored) {} }
        return null;
    }
    boolean installed(String pkg) { try { getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; } }
    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] g) { super.onRequestPermissionsResult(rc, p, g); event("refresh", "{}"); }
}
