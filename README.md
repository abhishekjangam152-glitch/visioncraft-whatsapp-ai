# VisionCraft AI — WhatsApp auto-reply (Android)

Phone-only WhatsApp assistant. It reads WhatsApp / WhatsApp Business notifications and replies with the
notification's own Reply button (like a smartwatch). No PC, no WhatsApp Web.

- `app/src/main/java/com/visioncraft/waai/engine/` — the bot (plain Java, tested by `test/EngineTest.java`)
- `app/src/main/assets/ui/index.html` — the control panel shown inside the app
- `BotService.java` — notification listener that replies on WhatsApp
- GitHub Actions builds `VisionCraft-AI.apk` on every push (Actions → latest run → Artifacts)
