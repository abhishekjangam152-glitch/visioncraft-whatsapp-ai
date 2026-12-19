<?php
// VisionCraft WhatsApp AI – owner-only dashboard: every copy of the app that is in use.
require_once __DIR__ . '/store.php';
session_set_cookie_params(['httponly' => true, 'samesite' => 'Strict', 'secure' => !empty($_SERVER['HTTPS'])]);
session_start();
header('X-Frame-Options: DENY');
header('Referrer-Policy: no-referrer');
header('X-Robots-Tag: noindex, nofollow');

$err = '';
if (isset($_POST['password'])) {
    usleep(400000); // slow down guessing
    if (ADMIN_PASSWORD !== 'change-this-password' && hash_equals(ADMIN_PASSWORD, (string)$_POST['password'])) {
        session_regenerate_id(true);
        $_SESSION['ok'] = true;
        $_SESSION['csrf'] = bin2hex(random_bytes(16));
        header('Location: ' . strtok($_SERVER['REQUEST_URI'], '?')); exit;
    }
    $err = ADMIN_PASSWORD === 'change-this-password' ? 'Set your password in config.php first.' : 'Wrong password';
}
if (isset($_GET['logout'])) { session_destroy(); header('Location: ' . strtok($_SERVER['REQUEST_URI'], '?')); exit; }
$in = !empty($_SESSION['ok']);

// ---- actions (JSON) ----
if ($in && isset($_POST['action'])) {
    header('Content-Type: application/json');
    if (!hash_equals($_SESSION['csrf'] ?? '', (string)($_POST['csrf'] ?? ''))) { http_response_code(403); exit('{"error":"expired, reload"}'); }
    $id = strtolower((string)($_POST['id'] ?? ''));
    $res = with_installs(function (&$all) use ($id) {
        if (!isset($all[$id])) return ['error' => 'not found'];
        switch ($_POST['action']) {
            case 'save':
                $all[$id]['note'] = mb_substr(trim((string)($_POST['note'] ?? '')), 0, 1000);
                $all[$id]['notice'] = mb_substr(trim((string)($_POST['notice'] ?? '')), 0, 300);
                $all[$id]['paused'] = ($_POST['paused'] ?? '') === '1';
                return ['ok' => true];
            case 'delete':
                unset($all[$id]); return ['ok' => true];
        }
        return ['error' => 'unknown action'];
    });
    echo json_encode($res); exit;
}
if ($in && isset($_GET['csv'])) {
    header('Content-Type: text/csv; charset=utf-8');
    header('Content-Disposition: attachment; filename="whatsapp-ai-clients-' . date('Y-m-d') . '.csv"');
    $o = fopen('php://output', 'w'); fwrite($o, "\xEF\xBB\xBF");
    fputcsv($o, ['Type', 'Business', 'App', 'Mobile', 'Version', 'Last seen', 'First seen', 'Bot on', 'AI', 'Products', 'Chats', 'Orders', 'Messages total', 'Replies total', 'Phone', 'Android', 'Paused', 'Note']);
    foreach (read_installs() as $r) fputcsv($o, [($r['platform'] ?? '') === 'pc' ? 'PC' : 'Android', $r['business'] ?? '', $r['app'] ?? '', $r['contact'] ?? '', $r['version'] ?? '', date('Y-m-d H:i', $r['lastSeen'] ?? 0), date('Y-m-d', $r['firstSeen'] ?? 0), !empty($r['botOn']) ? 'Yes' : 'No', $r['ai'] ?? '', $r['products'] ?? 0, $r['chats'] ?? 0, $r['orders'] ?? 0, $r['msgsTotal'] ?? 0, $r['repliesTotal'] ?? 0, $r['device'] ?? '', $r['android'] ?? '', !empty($r['paused']) ? 'Yes' : 'No', $r['note'] ?? '']);
    exit;
}
$rows = [];
if ($in) {
    $now = time();
    foreach (read_installs() as $id => $r) {
        $r['id'] = $id;
        $age = $now - ($r['lastSeen'] ?? 0);
        $r['state'] = $age <= ONLINE_MINUTES * 60 ? 'online' : ($age <= 86400 ? 'today' : ($age <= 7 * 86400 ? 'week' : 'gone'));
        unset($r['ip']);
        $rows[] = $r;
    }
    usort($rows, fn($a, $b) => ($b['lastSeen'] ?? 0) <=> ($a['lastSeen'] ?? 0));
}
function h($s) { return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8'); }
?><!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex,nofollow"><title>WhatsApp AI – Clients</title>
<style>
:root{--bg:#0f1115;--card:#171a20;--ln:#262b33;--tx:#eef1f5;--mut:#8b94a3;--ac:#ff4832;--ok:#22c55e;--am:#f59e0b;--red:#ef4444}
*{box-sizing:border-box}body{margin:0;font:15px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:var(--bg);color:var(--tx)}
header{position:sticky;top:0;z-index:2;background:#17191c;border-bottom:1px solid var(--ln);padding:12px 16px;display:flex;align-items:center;gap:10px}
header b{font-size:17px}header .sp{flex:1}a{color:var(--ac)}
main{max-width:1100px;margin:0 auto;padding:14px}
.tiles{display:grid;grid-template-columns:repeat(auto-fit,minmax(130px,1fr));gap:10px;margin-bottom:12px}
.tile{background:var(--card);border:1px solid var(--ln);border-radius:14px;padding:12px}.tile b{display:block;font-size:24px}.tile span{color:var(--mut);font-size:13px}
.bar{display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px}
input,textarea,select{background:#0f1115;color:var(--tx);border:1px solid var(--ln);border-radius:10px;padding:10px;font:inherit;width:100%}
.bar input{flex:1;min-width:180px;width:auto}
.chip{background:var(--card);border:1px solid var(--ln);color:var(--tx);border-radius:99px;padding:8px 12px;cursor:pointer;font:inherit}.chip.on{background:var(--ac);border-color:var(--ac);color:#fff}
.btn{background:var(--ac);color:#fff;border:0;border-radius:10px;padding:9px 14px;font:inherit;font-weight:600;cursor:pointer;text-decoration:none;display:inline-block}
.btn.gh{background:#232830;color:var(--tx)}.btn.red{background:#3a1414;color:#fca5a5}
.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(320px,1fr));gap:12px}
.c{background:var(--card);border:1px solid var(--ln);border-radius:16px;padding:14px;cursor:pointer}
.c.paused{border-color:var(--red)}
.top{display:flex;gap:10px;align-items:flex-start}.top .n{flex:1;min-width:0}.n b{display:block;font-size:16px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.mut{color:var(--mut);font-size:13px}
.dot{width:10px;height:10px;border-radius:50%;margin-top:6px;flex:none}.online{background:var(--ok);box-shadow:0 0 0 4px #22c55e33}.today{background:var(--am)}.week{background:#64748b}.gone{background:var(--red)}
.nums{display:grid;grid-template-columns:repeat(4,1fr);gap:6px;margin-top:10px;text-align:center}.nums div{background:#0f1115;border-radius:10px;padding:6px 2px}.nums b{display:block}.nums span{font-size:11px;color:var(--mut)}
.tags{display:flex;flex-wrap:wrap;gap:5px;margin-top:8px}.tag{font-size:12px;padding:2px 8px;border-radius:99px;background:#232830;color:var(--mut)}.tag.bad{background:#3a1414;color:#fca5a5}.tag.good{background:#12301d;color:#86efac}
dialog{background:var(--card);color:var(--tx);border:1px solid var(--ln);border-radius:16px;width:min(560px,94vw);padding:18px}dialog::backdrop{background:#000a}
label{display:block;font-weight:600;margin:12px 0 4px}.row{display:flex;gap:8px;flex-wrap:wrap;margin-top:14px}
.kv{display:grid;grid-template-columns:120px 1fr;gap:4px 10px;font-size:14px}.kv span{color:var(--mut)}
.spark{display:flex;align-items:flex-end;gap:2px;height:40px;margin-top:10px}.spark i{flex:1;background:var(--ac);border-radius:2px 2px 0 0;min-height:1px;opacity:.85}
.login{max-width:340px;margin:18vh auto;background:var(--card);border:1px solid var(--ln);border-radius:16px;padding:22px}
.empty{color:var(--mut);text-align:center;padding:40px}
</style></head><body>
<?php if (!$in): ?>
<form class="login" method="post"><h2 style="margin-top:0">🔒 WhatsApp AI – Clients</h2>
<label>Password</label><input type="password" name="password" autofocus required>
<?php if ($err): ?><p style="color:#fca5a5"><?= h($err) ?></p><?php endif; ?>
<div class="row"><button class="btn" style="width:100%">Open dashboard</button></div></form>
<?php else: ?>
<header><b>📱 WhatsApp AI – Clients</b><span class="sp"></span><a class="btn gh" href="?csv=1">⬇ CSV</a><a class="btn gh" href="?logout=1">Log out</a></header>
<main>
<div class="tiles" id="tiles"></div>
<div class="bar"><input id="q" placeholder="Search business, app, mobile, phone…" oninput="draw()">
<span id="filters"></span></div>
<div class="grid" id="list"></div>
</main>
<dialog id="dlg"></dialog>
<script>
const ROWS = <?= json_encode($rows, JSON_UNESCAPED_UNICODE | JSON_HEX_TAG | JSON_HEX_AMP | JSON_HEX_APOS | JSON_HEX_QUOT) ?>;
const CSRF = <?= json_encode($_SESSION['csrf']) ?>;
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const STATE = {online: 'Online now', today: 'Seen today', week: 'This week', gone: 'Not seen 7+ days'};
let filter = 'all';
function ago(t) { if (!t) return 'never'; const s = Date.now() / 1000 - t; if (s < 90) return 'just now'; if (s < 3600) return Math.round(s / 60) + ' min ago'; if (s < 86400) return Math.round(s / 3600) + ' h ago'; return Math.round(s / 86400) + ' days ago'; }
function date(t) { return t ? new Date(t * 1000).toLocaleString('en-IN', {day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit'}) : '—'; }
const wa = n => { let d = String(n || '').replace(/\D/g, ''); if (d.length === 10) d = '91' + d; return d.length >= 11 ? 'https://wa.me/' + d : ''; };
function tiles() {
  const today = new Date().toISOString().slice(0, 10);
  const sum = k => ROWS.reduce((a, r) => a + (r.state === 'online' || r.state === 'today' ? (r[k] || 0) : 0), 0);
  const t = [[ROWS.length, 'Copies installed'], [ROWS.filter(r => r.state === 'online').length, '🟢 Online now'], [ROWS.filter(r => r.platform === 'pc').length + ' / ' + ROWS.filter(r => r.platform !== 'pc').length, '💻 PC / 📱 Android'], [ROWS.filter(r => r.state === 'online' || r.state === 'today').length, 'Active today'],
    [sum('msgsToday'), 'Messages today'], [sum('repliesToday'), 'Bot replies today'], [ROWS.filter(r => !r.botOn || !r.listener || r.ai === 'none').length, '⚠️ Need help']];
  document.getElementById('tiles').innerHTML = t.map(x => `<div class="tile"><b>${x[0]}</b><span>${x[1]}</span></div>`).join('');
}
function issues(r) {
  const out = [];
  if (r.paused) out.push(['⛔ Paused by you', 'bad']);
  if (!r.botOn) out.push(['Bot OFF', 'bad']);
  if (!r.listener) out.push([r.platform === 'pc' ? 'WhatsApp not linked' : 'No notification access', 'bad']);
  out.unshift([r.platform === 'pc' ? '💻 PC' : '📱 Android', '']);
  if (r.ai === 'none') out.push(['No AI key', 'bad']); else out.push(['AI: ' + r.ai, 'good']);
  if (!r.products) out.push(['0 products', '']);
  return out;
}
function draw() {
  const q = document.getElementById('q').value.toLowerCase().trim();
  const F = {all: 'All', online: '🟢 Online', today: 'Today', pc: '💻 PC', android: '📱 Android', help: '⚠️ Need help', gone: 'Inactive', paused: '⛔ Paused'};
  document.getElementById('filters').innerHTML = Object.entries(F).map(([k, v]) => `<button class="chip ${filter === k ? 'on' : ''}" onclick="filter='${k}';draw()">${v}</button>`).join(' ');
  const list = ROWS.filter(r => {
    if (filter === 'online' && r.state !== 'online') return false;
    if (filter === 'today' && !(r.state === 'online' || r.state === 'today')) return false;
    if (filter === 'gone' && !(r.state === 'week' || r.state === 'gone')) return false;
    if (filter === 'paused' && !r.paused) return false;
    if (filter === 'pc' && r.platform !== 'pc') return false;
    if (filter === 'android' && r.platform === 'pc') return false;
    if (filter === 'help' && !(!r.botOn || !r.listener || r.ai === 'none')) return false;
    return !q || [r.business, r.app, r.contact, r.device, r.note, r.pkg, r.version].join(' ').toLowerCase().includes(q);
  });
  document.getElementById('list').innerHTML = list.length ? list.map(r => `<div class="c ${r.paused ? 'paused' : ''}" onclick="open1('${r.id}')">
    <div class="top"><div class="dot ${r.state}" title="${STATE[r.state]}"></div><div class="n"><b>${esc(r.business || '(no business name)')}</b>
    <div class="mut">${esc(r.app)} · v${esc(r.version)} · ${esc(ago(r.lastSeen))}</div></div></div>
    <div class="nums"><div><b>${r.msgsToday || 0}</b><span>msgs today</span></div><div><b>${r.repliesToday || 0}</b><span>replies</span></div><div><b>${r.chats || 0}</b><span>chats</span></div><div><b>${r.orders || 0}</b><span>orders</span></div></div>
    <div class="tags">${issues(r).map(t => `<span class="tag ${t[1]}">${esc(t[0])}</span>`).join('')}${r.note ? `<span class="tag">📝 ${esc(r.note.slice(0, 40))}</span>` : ''}</div></div>`).join('')
    : `<div class="empty">${ROWS.length ? 'Nothing matches.' : 'No copies have reported yet. Open the app on a phone with internet; it reports within a minute.'}</div>`;
}
function open1(id) {
  const r = ROWS.find(x => x.id === id); if (!r) return;
  const days = Object.entries(r.days || {}).slice(-30), mx = Math.max(1, ...days.map(d => d[1].msgs || 0)), w = wa(r.contact);
  const d = document.getElementById('dlg');
  d.innerHTML = `<div class="top"><div class="dot ${r.state}"></div><div class="n"><b style="white-space:normal">${esc(r.business || '(no business name)')}</b><div class="mut">${STATE[r.state]} · ${esc(ago(r.lastSeen))}</div></div><button class="btn gh" onclick="dlg.close()">✕</button></div>
    <div class="kv" style="margin-top:12px">
      <span>Mobile</span><div>${r.contact ? esc(r.contact) + (w ? ` · <a href="${w}" target="_blank" rel="noopener">WhatsApp</a> · <a href="tel:${esc(r.contact)}">Call</a>` : '') : '—'}</div>
      <span>App</span><div>${esc(r.app)} v${esc(r.version)}<div class="mut">${esc(r.pkg)}</div></div>
      <span>Business type</span><div>${esc(r.type || '—')}</div>
      <span>${r.platform === 'pc' ? 'Computer' : 'Phone'}</span><div>${esc(r.device)}${r.android ? ' · Android ' + esc(r.android) : ''}</div>
      <span>Bot</span><div>${r.botOn ? 'ON' : 'OFF'} · ${r.platform === 'pc' ? (r.listener ? 'WhatsApp linked ✓' : 'WhatsApp not linked ✗') : (r.listener ? 'notification access ✓' : 'no notification access ✗') + ' · auto-photos ' + (r.autosend ? '✓' : '✗')}</div>
      <span>AI</span><div>${esc(r.ai)}</div>
      <span>Products</span><div>${r.products || 0}</div>
      <span>All time</span><div>${r.msgsTotal || 0} messages · ${r.repliesTotal || 0} replies · ${r.chats || 0} chats · ${r.orders || 0} orders</div>
      <span>Last message</span><div>${esc(date(r.lastMsgAt))}</div>
      <span>Installed</span><div>${esc(date(r.firstSeen))}</div>
    </div>
    ${days.length ? `<div class="mut" style="margin-top:12px">Messages per day (last ${days.length} days)</div><div class="spark">${days.map(([k, v]) => `<i title="${k}: ${v.msgs || 0} msgs" style="height:${Math.round((v.msgs || 0) / mx * 100)}%"></i>`).join('')}</div>` : ''}
    <label>Your note (only you see this)</label><textarea id="note" rows="2" placeholder="Paid till March, plan ₹499/month…">${esc(r.note)}</textarea>
    <label>Message shown in their app (optional)</label><input id="notice" maxlength="300" value="${esc(r.notice)}" placeholder="e.g. Your plan renews on 1 Jan. Call VisionCraft.">
    <label style="display:flex;gap:8px;align-items:center;font-weight:400"><input type="checkbox" id="paused" style="width:auto" ${r.paused ? 'checked' : ''}> ⛔ Pause their bot (stops replying until you un-tick)</label>
    <div class="mut">Changes reach the phone at its next report (within 30 minutes, or when they open the app).</div>
    <div class="row"><button class="btn" onclick="save('${r.id}')">Save</button><button class="btn red" onclick="del('${r.id}')">Remove from list</button></div>`;
  d.showModal();
}
async function post(data) {
  const f = new FormData(); Object.entries({...data, csrf: CSRF}).forEach(([k, v]) => f.append(k, v));
  const r = await fetch(location.pathname, {method: 'POST', body: f, credentials: 'same-origin'});
  return r.json().catch(() => ({error: 'Server error'}));
}
async function save(id) {
  const r = ROWS.find(x => x.id === id);
  const res = await post({action: 'save', id, note: note.value, notice: notice.value, paused: paused.checked ? '1' : '0'});
  if (res.error) return alert(res.error);
  Object.assign(r, {note: note.value.trim(), notice: notice.value.trim(), paused: paused.checked});
  dlg.close(); tiles(); draw();
}
async function del(id) {
  if (!confirm('Remove this copy from the list? If the app is still in use it will appear again at its next report.')) return;
  const res = await post({action: 'delete', id});
  if (res.error) return alert(res.error);
  ROWS.splice(ROWS.findIndex(x => x.id === id), 1); dlg.close(); tiles(); draw();
}
tiles(); draw();
setTimeout(() => { if (!document.querySelector('dialog[open]')) location.reload(); }, 5 * 60 * 1000);
</script>
<?php endif; ?>
</body></html>
