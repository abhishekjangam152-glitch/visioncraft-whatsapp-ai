package com.visioncraft.waai;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.visioncraft.waai.engine.Json;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Reads WhatsApp / WhatsApp Business notifications and answers with the notification's own "Reply" button,
 * the same way a smartwatch replies. Works on the phone alone, no PC, no WhatsApp Web.
 */
public class BotService extends NotificationListenerService {
    static volatile BotService instance;
    /** Latest reply button per chat, so the app can also send order updates. */
    static final Map<String, Notification.Action> replyActions = new ConcurrentHashMap<>();
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Map<String, Boolean> seen = new LinkedHashMap<String, Boolean>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) { return size() > 600; }
    };

    @Override public void onListenerConnected() {
        instance = this;
        Core.get(this).st.log("✅ Connected to WhatsApp notifications");
    }
    @Override public void onListenerDisconnected() {
        instance = null;
        if (Build.VERSION.SDK_INT >= 24) requestRebind(new ComponentName(this, BotService.class));
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try { handle(sbn); } catch (Throwable t) { Core.get(this).st.log("⚠️ " + t.getClass().getSimpleName() + ": " + t.getMessage()); }
    }

    private void handle(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (!"com.whatsapp".equals(pkg) && !"com.whatsapp.w4b".equals(pkg)) return;
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle ex = n.extras;
        if (ex == null) return;
        Notification.Action act = replyAction(n);
        if (act == null) return;                                   // not a chat message
        if (Build.VERSION.SDK_INT >= 28 && ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)) return;
        CharSequence conv = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        if (conv != null && conv.length() > 0 && !Json.bool(Core.get(this).st.config, "replyToGroups", false)) return;

        String title = str(ex.getCharSequence(Notification.EXTRA_TITLE)).replaceAll("\\s*\\(\\d+ (new )?messages?\\)$", "").trim();
        if (title.isEmpty() || title.equalsIgnoreCase("WhatsApp") || title.equalsIgnoreCase("WhatsApp Business")) return;

        String text = null; long time = sbn.getPostTime(); boolean fromMe = false;
        Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
            Bundle last = (Bundle) msgs[msgs.length - 1];
            text = str(last.getCharSequence("text"));
            time = last.getLong("time", time);
            Object person = Build.VERSION.SDK_INT >= 28 ? last.getParcelable("sender_person") : null;
            CharSequence sender = last.getCharSequence("sender");
            if (person == null && (sender == null || sender.length() == 0)) fromMe = true;   // our own reply shown in the thread
        }
        if (text == null || text.isEmpty()) text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
        if (fromMe || text.isEmpty()) return;
        if (text.matches("(?i)^\\d+ new messages?$|^checking for new messages.*|^.*messages from \\d+ chats$")) return;

        String key = title + "|" + text + "|" + time;
        synchronized (seen) { if (seen.containsKey(key)) return; seen.put(key, true); }
        replyActions.put(title, act);

        final String chat = title, msg = media(text);
        exec.submit(() -> {
            Core core = Core.get(this);
            String reply = core.en.handle(chat, msg);
            if (reply == null) return;
            long delay = (long) Json.num(core.st.config, "replyDelaySeconds", 3);
            try { Thread.sleep(Math.max(0, Math.min(30, delay)) * 1000L); } catch (InterruptedException ignored) {}
            Notification.Action a = replyActions.get(chat);
            if (a == null) a = act;
            if (send(a, reply)) core.st.log("🤖 → " + chat + ": " + (reply.length() > 60 ? reply.substring(0, 60) + "…" : reply.replace('\n', ' ')));
            else core.st.log("⚠️ Could not reply to " + chat + " (notification was cleared). Open WhatsApp to reply.");
        });
    }

    /** WhatsApp shows media as "📷 Photo", "🎤 Voice message (0:07)" etc. */
    private static String media(String t) {
        if (t.startsWith("📷") || t.matches("(?i)^photo$")) return "[sent a photo] " + t.replaceFirst("^📷\\s*(Photo)?\\s*", "");
        if (t.startsWith("🎤") || t.startsWith("🎙") || t.matches("(?i)^(voice message|audio).*")) return "[sent a voice message]";
        if (t.startsWith("📄") || t.startsWith("📎")) return "[sent a document]";
        if (t.startsWith("🎥") || t.matches("(?i)^video.*")) return "[sent a video]";
        if (t.startsWith("📍")) return "[sent a location] " + t;
        return t;
    }

    private static String str(CharSequence c) { return c == null ? "" : c.toString().trim(); }

    static Notification.Action replyAction(Notification n) {
        Notification.Action best = null;
        if (n.actions != null) for (Notification.Action a : n.actions) {
            if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) { best = a; if (a.title != null && a.title.toString().toLowerCase().contains("reply")) return a; }
        }
        if (best != null) return best;
        for (Notification.Action a : new Notification.WearableExtender(n).getActions())
            if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) return a;
        return null;
    }

    boolean send(Notification.Action a, String text) {
        try {
            RemoteInput[] ris = a.getRemoteInputs();
            Intent intent = new Intent();
            Bundle b = new Bundle();
            for (RemoteInput ri : ris) b.putCharSequence(ri.getResultKey(), text);
            RemoteInput.addResultsToIntent(ris, intent, b);
            a.actionIntent.send(this, 0, intent);
            return true;
        } catch (PendingIntent.CanceledException e) {
            return false;
        }
    }

    /** Used by the app to send an order update into a chat the bot has seen. */
    static boolean sendTo(String chat, String text) {
        BotService s = instance;
        Notification.Action a = replyActions.get(chat);
        if (s == null || a == null) return false;
        boolean ok = s.send(a, text);
        if (!ok) replyActions.remove(chat);
        return ok;
    }
}
