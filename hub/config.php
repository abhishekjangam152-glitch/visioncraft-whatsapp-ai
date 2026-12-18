<?php
// ===== VisionCraft WhatsApp AI – owner hub settings =====
// 1) Change this password before uploading. Only you use it, to open the dashboard.
const ADMIN_PASSWORD = 'change-this-password';
// 2) Must match the app (Settings default "vc-waai-2026"). Leave as it is unless you change the app too.
const APP_KEY = 'vc-waai-2026';
// A copy counts as "online" if it reported within this many minutes (the app reports every 30 min).
const ONLINE_MINUTES = 45;
const DATA_FILE = __DIR__ . '/data/installs.json';
date_default_timezone_set('Asia/Kolkata');
