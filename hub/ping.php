<?php
// The app calls this every 30 minutes. It stores business name, version, phone model and counts.
require_once __DIR__ . '/store.php';
header('Content-Type: application/json');
if ($_SERVER['REQUEST_METHOD'] !== 'POST') { http_response_code(405); exit('{"error":"POST only"}'); }
$key = $_SERVER['HTTP_X_APP_KEY'] ?? '';
if (!hash_equals(APP_KEY, $key)) { http_response_code(403); exit('{"error":"bad key"}'); }
$raw = file_get_contents('php://input', false, null, 0, 20000);
$p = json_decode($raw, true);
if (!is_array($p) || !preg_match('/^[a-f0-9-]{16,64}$/i', $p['id'] ?? '')) { http_response_code(400); exit('{"error":"bad data"}'); }

$str = fn($k, $n = 120) => mb_substr(trim((string)($p[$k] ?? '')), 0, $n);
$int = fn($k) => max(0, (int)($p[$k] ?? 0));
$bool = fn($k) => !empty($p[$k]);
$now = time();
$today = date('Y-m-d');

$out = with_installs(function (&$all) use ($p, $str, $int, $bool, $now, $today) {
    $id = strtolower($p['id']);
    $r = $all[$id] ?? ['firstSeen' => $now, 'pings' => 0, 'days' => [], 'note' => '', 'notice' => '', 'paused' => false];
    foreach (['platform', 'app', 'pkg', 'version', 'business', 'type', 'contact', 'ai', 'device', 'android'] as $k) $r[$k] = $str($k);
    foreach (['products', 'chats', 'chatsToday', 'orders', 'ordersToday', 'msgsToday', 'repliesToday', 'msgsTotal', 'repliesTotal'] as $k) $r[$k] = $int($k);
    foreach (['botOn', 'listener', 'autosend'] as $k) $r[$k] = $bool($k);
    if ($r['platform'] === '') $r['platform'] = 'android';
    $r['lastMsgAt'] = (int)(($p['lastMsgAt'] ?? 0) / 1000);
    $r['lastSeen'] = $now;
    $r['ip'] = $_SERVER['REMOTE_ADDR'] ?? '';
    $r['pings']++;
    $r['days'][$today] = ['msgs' => $r['msgsToday'], 'replies' => $r['repliesToday']];
    if (count($r['days']) > 60) $r['days'] = array_slice($r['days'], -60, null, true);
    $all[$id] = $r;
    return ['ok' => true, 'notice' => $r['notice'], 'paused' => (bool)$r['paused']];
});
echo json_encode($out, JSON_UNESCAPED_UNICODE);
