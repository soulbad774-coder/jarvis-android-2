# Installing JARVIS

JARVIS isn't on the Play Store, so it's installed from the APK file.

1. **Download** `JARVIS-<version>-Android.apk` from the [Releases](../../releases) page,
   on your phone.
2. *(Optional, recommended)* **Check the file.** The release notes list its SHA-256; it must
   match. Every release is signed with the same key, whose SHA-256 fingerprint is
   `01:4C:15:BC:4A:2C:E2:05:FC:F0:35:35:BB:08:70:8D:78:BA:89:E4:C6:1B:FD:16:E5:83:F2:A0:7A:F2:5C:3B`.
   Android refuses to update JARVIS with a file signed by any other key.
3. **Open the APK.** Android asks to allow installing from your browser or Files app
   ("Install unknown apps"): allow it for that app, then tap **Install**.
4. **Open JARVIS** and follow the setup: allow the microphone. The free Gemini API key from
   [Google AI Studio](https://aistudio.google.com/apikey) is optional: voice navigation and
   phone commands (open apps, numbers, back, volume, torch, time) work without it; questions
   and messages need it.

## Voice control (for someone who can't easily touch the phone)

A helper does these steps once, by touch:

1. **Phone control:** JARVIS → Settings → Permissions → Phone control → Turn on → JARVIS → On.
   On Android 13+, Android first blocks this for installed-from-file apps: open
   **Settings → Apps → JARVIS → ⋮ (top right) → Allow restricted settings**, then turn on JARVIS
   under **Settings → Accessibility → Installed apps**.
2. **Keep it running:** Settings → Permissions → Background running → set JARVIS to
   **Unrestricted** (Samsung: Battery → Unrestricted), so the phone doesn't cut a conversation
   short in other apps.
3. **How long JARVIS waits for the next command:** Settings → Voice control → Wait for my next
   command: 15, 20, 30 or 60 seconds, or "Until I say stop" (default 20 seconds).
4. *(Optional)* Make JARVIS the phone's assistant (Settings → Gemini → Default assistant), so a
   long-press on Home starts it.

Then tap the mic and say: "open YouTube" → "show numbers" → "tap 5" → "scroll down" →
"go back" → "hide numbers". Hindi and Hinglish work too ("नंबर दिखाओ", "पाँच दबाओ",
"नीचे स्क्रीन करो", "वापस जाओ", or "numbers dikhao", "paanch dabao", "wapas jao").
Say "help" to hear the commands.

- **"Stop"** or **"stop listening"**: listening ends; tap the mic to start again.
- **"Turn off Jarvis" / "Jarvis band karo"**: also ends screen control.
- **"Microphone off"**: all listening stops until someone taps the mic.

JARVIS listens only after the mic is tapped (there is no wake word), and lets go of the
microphone as soon as listening ends.

## Optional features

- **Notification briefing** ("What did I miss?", "WhatsApp ka summary batao"): Settings →
  Notification briefing → Notification access → Open → JARVIS → Allow. To have the phone read
  briefings itself, turn on "Read on the phone" and tick the apps it may read.
- **Locked phone:** safe requests (time, weather, battery, torch, volume, music, alarms, timers,
  general questions) and calls confirmed by voice work while the phone stays locked; nothing
  personal is read.

## Updating

Download the newer APK and open it: it installs over the old one and keeps your settings.
Settings for features that were removed (wake word, floating orb, talk over, wave to interrupt,
voice volume, routine learning) are ignored; anything they saved stays on the phone.

## Uninstalling

Settings → Apps → JARVIS → Uninstall. This deletes everything JARVIS stored.
