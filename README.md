# JARVIS for Android

A voice assistant for your Android phone that talks in **English, Hindi and Hinglish**, uses your
apps for you, and **asks before anything risky**. It runs on Google Gemini with **your own free
API key**: no account, no subscription, no other AI app needed.

> **Download:** the latest signed APK is on the [Releases](../../releases) page.
> Install steps: [INSTALL.md](INSTALL.md).

## What it can do

- **Talk:** tap the mic in JARVIS (or use it as your phone's assistant) and speak, or type.
  It keeps listening for your next command for as long as you choose (15 s to "until I say
  stop"); say "stop" or "stop listening" to end.
- **Your messages:** choose which apps may trigger an incoming-message prompt and switch each app on or off. JARVIS asks before reading a new message and can draft a suggested reply; sending still requires an exact read-back and your explicit confirmation. "What did I miss?" summarizes recent notifications (codes hidden, scam links flagged).
- **Music:** queues up to 20 matching tracks, advances automatically, and can repeat the whole queue indefinitely. Use the Settings switch or say "loop on" / "loop off"; next and previous controls work with the inbuilt player.
- **Floating orb:** animated blue arrow orb with optional spoken-word captions; captions can be switched off in Settings.
- **Calls, WhatsApp, SMS, email:** opens the right app with everything filled in; you tap
  Send or Call.
- **Calendar:** "what's on today?", "add a meeting tomorrow at 4" (you tap Save).
- **Memory:** "remember I parked on level 2", then ask for it later.
- **Use any app** (with Phone control on): reads the screen, taps, types and scrolls; can tap
  image-only buttons by looking at the screen. By voice: "show numbers", "tap 5", "scroll down",
  "go back", also in Hindi ("नंबर दिखाओ", "पाँच दबाओ", "नीचे स्क्रीन करो", "वापस जाओ").
- **Phone basics:** alarms, timers, reminders, music, volume, flashlight, weather.
- **Research without a browser:** "search the web for…" answers inside JARVIS with source names (your Gemini key).
- **Write code and prompts:** "write a Python script that…" saves a file and copies it; "make a good prompt for…".
- **Screen off, power off, restart:** only after three confirmations (your request, your spoken "yes", your tap on Allow).
- **Scam and urgency aware:** fake KYC/"digital arrest"/lottery messages are flagged; urgent messages come first.

See [CHANGELOG.md](CHANGELOG.md) and [ROADMAP.md](ROADMAP.md).

## Safety rules (in code, not just in the AI's instructions)

- It **never pays** or types a password or OTP, or opens banking, UPI, password-manager,
  Play Store or Settings apps. Voice unlock asks for the phone PIN each time; JARVIS never
  stores or logs it. At other sensitive steps it shows a **"Your turn"** card and waits for you.
- Send, Call, Delete, Book and similar taps show an **Allow** card that only your finger can press.
- Text from other people (screens, messages, emails, invites) can't make it act: after reading
  it, calls, messages, bookings and memory changes need your tap.
- Memory refuses anything that looks like a password, PIN, OTP or card number.

See [PRIVACY.md](PRIVACY.md) for exactly what leaves the phone.

## What you need

- Android 10 or newer (Android 11+ for "tap by sight").
- A free **Gemini API key** from [Google AI Studio](https://aistudio.google.com/apikey).
  The free tier has daily limits; on the free tier Google may use requests to improve its
  products. Turning on billing for your key raises the limits and stops that.

## Build it yourself

Requirements: JDK 17 and the Android SDK (platform 36, NDK 27.0.12077973, CMake 3.22.1).

```bash
./gradlew :app:assembleGithubDebug
./gradlew :app:testGithubDebugUnitTest
```

The APK is written to `app/build/outputs/apk/github/debug/`. The first build downloads the
offline speech model (Vosk, Apache-2.0) and checks it against a pinned SHA-256. Release builds
are signed with a key passed in through the `JARVIS_KEYSTORE` and `JARVIS_KEYSTORE_PASSWORD`
environment variables; without them the release APK is unsigned.

## Licence

[GNU GPL v3.0 or later](LICENSE): you may use, study, change and share JARVIS, even
commercially, but if you share a changed version you must publish its full source code under
the same licence. Third-party parts and their licences: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

JARVIS is an independent hobby project. It is not affiliated with or endorsed by Google,
WhatsApp, Marvel or any other company named here.
