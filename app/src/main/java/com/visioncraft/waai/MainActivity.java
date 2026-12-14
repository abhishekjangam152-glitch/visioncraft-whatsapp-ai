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
import android.widget.Toast;

import com.visioncraft.waai.engine.Api;
import com.visioncraft.waai.engine.Json;
import com.visioncraft.waai.engine.Store;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int PICK_CSV = 1, SAVE_FILE = 2, PICK_BACKUP = 3;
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
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/ui/index.html");
        setContentView(web);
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
    String version() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "1.0"; } }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) { pendingExport = null; return; }
        Uri uri = data.getData();
        new Thread(() -> {
            try {
                if (req == PICK_CSV || req == PICK_BACKUP) {
                    String text;
                    try (InputStream in = getContentResolver().openInputStream(uri)) { text = Store.readAll(in); }
                    if (req == PICK_CSV) event("import", core.api.importProductsCsv(text));
                    else event("import", core.api.importBackup(text));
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
        @JavascriptInterface public String getState() {
            Map<String, Object> perm = new LinkedHashMap<>();
            perm.put("listener", listenerOn()); perm.put("battery", batteryOk()); perm.put("alerts", alertsOk());
            return api.getState(perm, version());
        }
        @JavascriptInterface public String getChats() { return api.getChats(); }
        @JavascriptInterface public String getChat(String k) { return api.getChat(k); }
        @JavascriptInterface public String getOrders() { return api.getOrders(); }
        @JavascriptInterface public String getProducts() { return api.getProducts(); }
        @JavascriptInterface public String getHealth() { return api.getHealth(); }
        @JavascriptInterface public void saveConfig(String j) { api.saveConfig(j); }
        @JavascriptInterface public void setBotEnabled(boolean on) { api.setBotEnabled(on); }
        @JavascriptInterface public void setChatPaused(String k, boolean p) { api.setChatPaused(k, p); }
        @JavascriptInterface public String setOrderStatus(String id, String status, boolean notify) {
            Map<String, Object> r = Json.obj(api.setOrderStatus(id, status));
            Map<String, Object> out = new LinkedHashMap<>();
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
                Toast.makeText(MainActivity.this, "Find \"VisionCraft AI\" and turn it ON", Toast.LENGTH_LONG).show();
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
        @JavascriptInterface public void openAppInfo() {
            runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        }
    }
    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] g) { super.onRequestPermissionsResult(rc, p, g); event("refresh", "{}"); }
}
