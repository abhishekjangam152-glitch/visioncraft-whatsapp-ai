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
        en.hasPhoto = id -> new java.io.File(PhotoProvider.dir(app), Engine.safeId(id) + ".jpg").exists();
        en.photoRequest = this::photoAlert;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "Orders & urgent chats", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("New orders, registrations and customers who need you");
            app.getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }
    public static synchronized Core get(Context c) { if (inst == null) inst = new Core(c); return inst; }

    /** "📷 Ravi wants photos — tap to send": opens WhatsApp's share screen with the photos ready. */
    void photoAlert(String chat, java.util.List<String> ids) {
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
