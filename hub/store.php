<?php
require_once __DIR__ . '/config.php';

/** Read-modify-write the installs file under a lock. $fn gets the array by reference. */
function with_installs(callable $fn) {
    if (!is_dir(dirname(DATA_FILE))) mkdir(dirname(DATA_FILE), 0755, true);
    $fp = fopen(DATA_FILE, 'c+');
    if (!$fp) { http_response_code(500); exit('Cannot open data file'); }
    flock($fp, LOCK_EX);
    $raw = stream_get_contents($fp);
    $all = $raw ? json_decode($raw, true) : [];
    if (!is_array($all)) $all = [];
    $result = $fn($all);
    ftruncate($fp, 0); rewind($fp);
    fwrite($fp, json_encode($all, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES));
    fflush($fp); flock($fp, LOCK_UN); fclose($fp);
    return $result;
}
function read_installs() {
    if (!file_exists(DATA_FILE)) return [];
    $fp = fopen(DATA_FILE, 'r'); flock($fp, LOCK_SH);
    $all = json_decode(stream_get_contents($fp), true);
    flock($fp, LOCK_UN); fclose($fp);
    return is_array($all) ? $all : [];
}
