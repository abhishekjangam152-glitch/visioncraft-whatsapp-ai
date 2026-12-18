# VisionCraft AI — WhatsApp auto-reply (Android)

Phone-only WhatsApp assistant. It reads WhatsApp / WhatsApp Business notifications and replies with the
notification's own Reply button (like a smartwatch). No PC, no WhatsApp Web.

- `app/src/main/java/com/visioncraft/waai/engine/` — the bot (plain Java, tested by `test/EngineTest.java`)
- `app/src/main/assets/ui/index.html` — the control panel shown inside the app
- `BotService.java` — notification listener that replies on WhatsApp
- GitHub Actions builds `VisionCraft-AI.apk` on every push (Actions → latest run → Artifacts)

## Customise for any business (inside the app)

Settings → **🎨 Branding & look**: logo, app title, tagline, main and button colours, assistant name, footer text.
Settings → **🧩 Business type**: fills a ready welcome message and business info (shop, restaurant, clinic, salon,
web/IT agency, Vastu/astrology, classes, home services). Settings → **✍️ Bot messages**: change every fixed reply.
Settings → Backup → **Save / Load brand kit**: copy one brand's look and words to another phone.

## Branded app for a client (own app name + home-screen icon)

The name and icon on the phone's home screen are inside the APK, so each client gets their own build:

1. GitHub → this repo → **Actions** → **Build APK** → **Run workflow**.
2. Fill in **App name** (e.g. `SSV Bot`), **Short id** (e.g. `ssv`), **logo link** (a direct link to a PNG/JPG,
   or upload the logo to the repo as `brands/ssv/icon.png` and leave the link empty), colour and business name.
3. **Run workflow**. In about 5 minutes the APK is in the `builds` branch → `clients/SSV-Bot.apk`
   (and under the run's Artifacts).

Each short id is a separate app (`com.visioncraft.waai.<id>`), so several clients' apps can be on one phone and
updates of one never replace another. Keep using the same short id for a client's updates.
Optional: `brands/<id>/brand.json` (a brand kit saved from the app) gives that client's app its starting
settings, messages and logo on first start.

## Owner hub: see every copy in use (only you)

Every copy of the app reports every 30 minutes (and when it is opened) to `https://visionncraftt.com/waai/ping.php`:
business name, owner mobile, app name/version, phone model, bot on/off, AI set or not, and message/order counts.
Never customer messages or customer numbers. Upload the `hub` folder to Hostinger as `public_html/waai`,
set the password in `config.php`, then open `https://visionncraftt.com/waai/`. From there you can add notes,
show a message in a client's app, or pause a client's bot.
