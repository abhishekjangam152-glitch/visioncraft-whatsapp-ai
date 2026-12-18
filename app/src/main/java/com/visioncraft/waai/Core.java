package com.visioncraft.waai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.visioncraft.waai.engine.Ai;
import com.visioncraft.waai.engine.Api;
import com.visioncraft.waai.engine.Engine;
import com.visioncraft.waai.engine.Store;

/** One shared bot for the screen and the background service (same process). */
public final class Core {
    private static Core inst;
    public final Store st;
    public final Ai ai;
    public final Engine en;
    public final Api api;
    private final Context app;
    private static final String CH = "alerts";
    private int nid = 100;

    private Core(Context c) {
        app = c.getApplicationContext();
        st = new Store(app.getFilesDir());
        ai = new Ai();
        en = new Engine(st, ai, this::alert);
        api = new Api(st, en, ai);
        PhotoProvider.AUTH = app.getPackageName() + ".photos";
        api.appLabel = label(app);
        try (java.io.InputStream in = app.getAssets().open("brand.json")) { api.seedBrand(Store.readAll(in)); }
        catch (Exception ignored) { /* the standard VisionCraft build has no brand file */ }
        en.hasPhoto = id -> new java.io.File(PhotoProvider.dir(app), Engine.safeId(id) + ".jpg").exists();
        en.photoRequest = this::photoAlert;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "Orders & urgent chats", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("New orders, registrations and customers who need you");
            app.getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }
    // ---------- VisionCraft hub heartbeat (owner-only dashboard) ----------
    private java.util.concurrent.ScheduledExecutorService hb;
    /** Starts the 30-minute heartbeat once per process; safe to call many times. */
    public synchronized void startHeartbeat() {
        if (hb != null) return;
        hb = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        hb.scheduleWithFixedDelay(this::beat, 15, 30 * 60, java.util.concurrent.TimeUnit.SECONDS);
    }
    /** Send one heartbeat now (in the background). */
    public void beatSoon() { new Thread(this::beat).start(); }
    private void beat() {
        try {
            java.util.Map<String, Object> dev = new java.util.LinkedHashMap<>();
            dev.put("device", (Build.MANUFACTURER + " " + Build.MODEL).trim());
            dev.put("android", Build.VERSION.RELEASE);
            String l = android.provider.Settings.Secure.getString(app.getContentResolver(), "enabled_notification_listeners");
            dev.put("listener", l != null && l.contains(app.getPackageName()));
            dev.put("autosend", AutoSendService.enabled(app));
            String ver; try { ver = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName; } catch (Exception e) { ver = "?"; }
            com.visioncraft.waai.engine.Heartbeat.send(st, com.visioncraft.waai.engine.Heartbeat.payload(st, api.appLabel, app.getPackageName(), ver, dev));
        } catch (Throwable ignored) { }
    }
    static String label(Context c) { try { return String.valueOf(c.getApplicationInfo().loadLabel(c.getPackageManager())); } catch (Exception e) { return "WhatsApp AI"; } }
    public static synchronized Core get(Context c) { if (inst == null) { inst = new Core(c); inst.startHeartbeat(); } return inst; }

    /** Customer typed PHOTO: send the photos by itself (Accessibility on), or show a tap-to-send notification. */
    void photoAlert(String chat, java.util.List<String> ids) {
        java.util.ArrayList<android.net.Uri> uris = new java.util.ArrayList<>(); StringBuilder cap = new StringBuilder();
        String cur = com.visioncraft.waai.engine.Json.str(st.config, "currency", "₹");
        java.util.List<String> sent = new java.util.ArrayList<>();
        for (String id : ids) {
            java.io.File f = new java.io.File(PhotoProvider.dir(app), Engine.safeId(id) + ".jpg");
            if (!f.exists() || uris.size() >= 30) continue;
            uris.add(PhotoProvider.uri(f.getName())); sent.add(id);
            java.util.Map<String, Object> p = en.cat.byId(id);
            if (p != null) cap.append("• ").append(com.visioncraft.waai.engine.Json.str(p, "name", "")).append(" — ").append(cur)
                .append(String.format(java.util.Locale.ENGLISH, "%,.0f", com.visioncraft.waai.engine.Json.num(p, "price", 0))).append("\n");
        }
        if (uris.isEmpty()) return;
        String jid = com.visioncraft.waai.engine.Json.str(st.chat(chat), "jid", "");
        boolean auto = com.visioncraft.waai.engine.Json.bool(st.config, "autoSendPhotos", true)
            && AutoSendService.send(app, chat, jid.isEmpty() ? null : jid, sent, uris, uris.size() == 1 ? cap.toString().trim() : null);
        if (!auto) photoNotification(chat, sent);
    }
    /** "📷 Ravi wants photos — tap to send": opens WhatsApp's share screen with the photos ready. */
    void photoNotification(String chat, java.util.List<String> ids) {
        try {
            Intent i = new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .setAction("waai.SEND_PHOTOS." + System.currentTimeMillis())
                .putExtra("sendPhotos", com.visioncraft.waai.engine.Json.stringify(ids)).putExtra("chat", chat);
            PendingIntent pi = PendingIntent.getActivity(app, nid, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            String text = "Tap to send " + ids.size() + (ids.size() == 1 ? " photo" : " photos") + ", then choose " + chat + "'s chat in WhatsApp.";
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(app, CH) : new Notification.Builder(app);
            b.setSmallIcon(R.drawable.ic_stat).setContentTitle("📷 " + chat + " wants photos").setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(pi);
            if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH);
            app.getSystemService(NotificationManager.class).notify(nid++, b.build());
        } catch (Exception ignored) { }
    }
    void alert(String title, String text) {
        try {
            Intent i = new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(app, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(app, CH) : new Notification.Builder(app);
            b.setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(pi);
            if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH);
            app.getSystemService(NotificationManager.class).notify(nid++, b.build());
        } catch (Exception ignored) { /* no permission: the alert is still in the activity log */ }
    }
}
