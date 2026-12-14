package com.visioncraft.waai;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Sends product photos into a customer's WhatsApp chat by itself:
 * opens WhatsApp's share screen for that chat with the photos attached, then taps Send.
 * Works only while the phone is unlocked; jobs wait for the next unlock.
 */
public class AutoSendService extends AccessibilityService {
    static volatile AutoSendService inst;
    static final class Job { String chat, jid, caption; ArrayList<Uri> uris; List<String> ids = new ArrayList<>(); boolean picked; int sends; long started, lastClick; }
    private static final ArrayDeque<Job> queue = new ArrayDeque<>();
    private Job cur;
    private final Handler h = new Handler(Looper.getMainLooper());
    private BroadcastReceiver unlock;

    static boolean enabled(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(new ComponentName(c, AutoSendService.class).flattenToString());
    }
    static boolean ready() { return inst != null; }

    static void enqueue(Job j) {
        synchronized (queue) { queue.add(j); }
        AutoSendService s = inst;
        if (s != null) s.h.post(s::next);
    }

    @Override protected void onServiceConnected() {
        inst = this;
        unlock = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { h.postDelayed(AutoSendService.this::next, 800); } };
        IntentFilter f = new IntentFilter(Intent.ACTION_USER_PRESENT);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(unlock, f, Context.RECEIVER_EXPORTED); else registerReceiver(unlock, f);
        Core.get(this).st.log("✅ Auto-send photos is ON");
        next();
    }
    @Override public boolean onUnbind(Intent i) { inst = null; try { unregisterReceiver(unlock); } catch (Exception ignored) {} return super.onUnbind(i); }
    @Override public void onInterrupt() { }

    private boolean phoneLocked() {
        KeyguardManager k = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        PowerManager p = (PowerManager) getSystemService(POWER_SERVICE);
        return (k != null && k.isKeyguardLocked()) || (p != null && !p.isInteractive());
    }

    /** Start the next job: open WhatsApp's share screen (straight into the chat when we know the customer's WhatsApp ID). */
    void next() {
        if (cur != null) return;
        if (phoneLocked()) return;                     // try again when the phone is unlocked
        Job j; synchronized (queue) { j = queue.poll(); }
        if (j == null) return;
        cur = j; j.started = System.currentTimeMillis();
        String pkg = MainActivity.installedPkg(this);
        Intent i = new Intent(j.uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg");
        if (j.uris.size() == 1) i.putExtra(Intent.EXTRA_STREAM, j.uris.get(0)); else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, j.uris);
        ClipData clip = ClipData.newRawUri("photos", j.uris.get(0)); for (int k = 1; k < j.uris.size(); k++) clip.addItem(new ClipData.Item(j.uris.get(k)));
        i.setClipData(clip);
        if (j.caption != null) i.putExtra(Intent.EXTRA_TEXT, j.caption);
        if (j.jid != null) i.putExtra("jid", j.jid);
        if (pkg != null) i.setPackage(pkg);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(i); } catch (Exception e) { fail("could not open WhatsApp"); return; }
        final Job mine = j;
        h.postDelayed(() -> { if (cur == mine) fail("timed out"); }, 25000);
        h.postDelayed(this::tick, 1500);
    }

    private void done() {
        Core.get(this).st.log("📷 Sent " + cur.uris.size() + (cur.uris.size() == 1 ? " photo to " : " photos to ") + cur.chat);
        cur = null;
        h.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_HOME), 700);
        h.postDelayed(this::next, 2500);
    }
    private void fail(String why) {
        Job j = cur; cur = null;
        if (j == null) return;
        Core.get(this).st.log("⚠️ Could not send photos to " + j.chat + " automatically (" + why + ")");
        Core.get(this).photoNotification(j.chat, j.ids);
        h.postDelayed(this::next, 1500);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { if (cur != null) h.removeCallbacks(tickRunner); h.postDelayed(tickRunner, 350); }
    private final Runnable tickRunner = this::tick;

    /** Look at WhatsApp's screen and do the next step: pick the chat (if needed), then tap Send until the photos are gone. */
    private void tick() {
        Job j = cur; if (j == null) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { h.postDelayed(tickRunner, 600); return; }
        String pkg = String.valueOf(root.getPackageName());
        if (!pkg.startsWith("com.whatsapp")) { h.postDelayed(tickRunner, 600); return; }
        long now = System.currentTimeMillis();
        AccessibilityNodeInfo send = findSend(root);
        if (send != null) {
            if (now - j.lastClick > 1200) { clickable(send).performAction(AccessibilityNodeInfo.ACTION_CLICK); j.lastClick = now; j.sends++; }
            h.postDelayed(tickRunner, 900);
            return;
        }
        if (j.jid == null && !j.picked) {             // WhatsApp's "Send to…" list: tap the customer's chat
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(j.chat)) {
                if (n.getText() != null && n.getText().toString().trim().equalsIgnoreCase(j.chat)) {
                    AccessibilityNodeInfo c = clickable(n);
                    if (c != null) { c.performAction(AccessibilityNodeInfo.ACTION_CLICK); j.picked = true; j.lastClick = now; break; }
                }
            }
            h.postDelayed(tickRunner, 900);
            return;
        }
        // no Send button left after we tapped it: the photos are sent
        if (j.sends > 0 && now - j.lastClick > 1800) { done(); return; }
        h.postDelayed(tickRunner, 700);
    }

    private static AccessibilityNodeInfo findSend(AccessibilityNodeInfo root) {
        for (String id : new String[]{"com.whatsapp:id/send", "com.whatsapp.w4b:id/send", "com.whatsapp:id/send_media_btn", "com.whatsapp.w4b:id/send_media_btn"}) {
            List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(id);
            for (AccessibilityNodeInfo n : l) if (n.isVisibleToUser() && n.isEnabled()) return n;
        }
        return byDesc(root, 0);
    }
    private static AccessibilityNodeInfo byDesc(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 40) return null;
        CharSequence d = n.getContentDescription();
        if (d != null && d.toString().trim().equalsIgnoreCase("send") && n.isVisibleToUser()) return n;
        for (int i = 0; i < n.getChildCount(); i++) { AccessibilityNodeInfo r = byDesc(n.getChild(i), depth + 1); if (r != null) return r; }
        return null;
    }
    private static AccessibilityNodeInfo clickable(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo c = n;
        for (int i = 0; c != null && i < 8; i++) { if (c.isClickable()) return c; c = c.getParent(); }
        return n;
    }

    /** Called by the bot when a customer types PHOTO. */
    static boolean send(Context ctx, String chat, String jid, List<String> ids, ArrayList<Uri> uris, String caption) {
        if (inst == null || uris.isEmpty()) return false;
        Job j = new Job(); j.chat = chat; j.jid = jid; j.uris = uris; j.caption = caption; j.ids = new ArrayList<>(ids);
        enqueue(j);
        return true;
    }
}
