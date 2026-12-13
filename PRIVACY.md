# Privacy

Last updated: 12 December 2026 (version 0.2.2: no wake word, floating orb or routine learning). This policy covers both editions of JARVIS:
the **GitHub APK** and the **Google Play** build. Where they differ, it says so.

## In short

- JARVIS listens only after you tap the mic; there is no wake word. Voice navigation (back,
  home, scroll, numbers) and simple phone commands run **on your phone**. Nothing is sent for them.
- When you ask something the phone can't handle, it goes to **Google Gemini with your own API
  key**. JARVIS works without a key; then nothing goes to Gemini at all.
- **Usage statistics are off** until you turn them on. When on, they are a few counts sent to
  Google Analytics for Firebase, never what you say or what is on your screen.
- Both editions show ads from Google AdMob: a small banner now and then on JARVIS's own Activity
  page and, at most twice a day, a full-screen ad after a conversation ends on JARVIS's screen.
  Never while it is listening or over other apps. The ad-free pass (Play build only) removes them.

## What stays on your phone

- Your Gemini API key (encrypted with an Android Keystore key; never in logs or statistics).
- What the screen shows, when you say "show numbers": the list of buttons is read on the phone to
  place the numbers and is never stored or sent.
- Notes you ask it to remember and your settings (app-private storage, no cloud backup).
  Routines and habits learned by earlier versions stay stored but are no longer used.
- Notifications it reads for "what did I miss?" and "watch my messages": in memory only, at most
  12 hours, gone when the app stops. One-way fingerprints of what it already told you (never the
  text) are shared by both, so nothing is repeated.
- A diagnostic log with timings and states, **never your words**, screen text or keys.

## Speech recognition

Your command is heard by the phone's own speech recogniser (Android's on-device service) or by
JARVIS's offline model. Only if you turn on **"Use phone's speech service"** in Settings may
the phone's speech service (usually Google) receive the command audio over the internet, under
that service's own privacy terms.

## What goes to Google Gemini, and when

Only during a Gemini conversation, with **your own key**:

- What you say or type, and JARVIS's answers.
- Results of the tools it uses for your request, e.g. a summary of your notifications (codes
  hidden), your calendar for the day you asked about, or a note you asked it to recall.
- **GitHub APK only:** the text of the screen when you ask it to use an app, and a screenshot for
  "tap by sight". The **Play build never sends your screen to Gemini** and Gemini never operates
  your phone there.

Google handles that data under the Gemini API terms for your key (on the free tier Google may use
it to improve its products; with billing on, it says it doesn't).

## Usage statistics (optional, both editions)

Off until you turn on "Share anonymous usage counts" in Settings. When on, Google Analytics for
Firebase receives:

- Which kind of command finished (from a fixed list such as "Back" or "Show numbers"), whether it
  worked, and roughly how long it took (e.g. "2-5 s").
- App opens and time JARVIS was on screen (Firebase's standard engagement measure), and that an
  ad-free pass was verified.
- Firebase's app-instance ID and basic device information (model, Android version, country from
  the network).

It never receives audio, words, transcripts, contacts, messages, screen contents, button labels,
app names you open, API keys, purchase tokens or the advertising ID. Turning it off stops
collection and resets the Analytics data on the phone.

## Ads (both editions) and the ad-free pass (Play build only)

- **AdMob** shows banner ads on JARVIS's Activity page and, at most twice a day and 30 minutes
  apart, a full-screen ad right after a conversation ends while JARVIS's own screen is open.
  Never during listening, commands, confirmations, number navigation, on the lock screen, over
  other apps. To serve and measure ads, Google may
  use the advertising ID, IP address and device information under Google's own policies. Where
  the law requires consent (e.g. EEA/UK), Google's consent form is offered in Settings → Ad
  privacy choices, and no ads load until you answer.
- **Ad-free pass (₹99, 12 months, no automatic renewal), Play build only:** bought through Google Play. To
  confirm it, the purchase token is sent to the developer's verification server, which checks it
  with Google Play and returns a signed receipt. The server keeps no record of the token.

## Other services

- **Open-Meteo** gets the city name when you ask about the weather.
- Apps JARVIS opens for you (YouTube, WhatsApp, Calendar…) follow their own privacy policies.

## Routine learning (removed in 0.2.2)

Earlier versions could learn which commands you use together. From 0.2.2 JARVIS learns nothing
from use and ignores anything saved before; that saved data stays on the phone until you
uninstall JARVIS or clear its storage.

## Notification briefing (optional, off by default)

Nothing is read until you allow notification access. When you ask "What did I miss?", JARVIS
says who wrote, what the visible preview says and a possible next step; if a preview is hidden it
says so and never guesses. Words in a notification never make JARVIS act; a reply is only
drafted and is sent after you say yes. With "Read on the phone" on and apps you chose, JARVIS
reads aloud, on the phone, the sender, time and visible preview of new notifications from those
apps. Codes, bank and payment alerts are named but never read; on a locked phone it gives counts
only; unplugging headphones stops it. It keeps one-way fingerprints of what it already read (never
the text) so it can say only what's new. Notifications are never sent to Gemini by the briefing,
never used for learning, and never logged. With "Read on the phone" off, "What did I miss?"
goes to Gemini (with your key) as a summary of recent notifications, codes hidden.

## On the lock screen

When JARVIS is started on a locked phone (for example as the phone's assistant), anyone near it can
ask the time, weather, battery, flashlight, volume, music, alarms and timers, ask general
questions, and call your contacts after answering yes to "Call …?". On a locked phone JARVIS
reads nothing personal (messages, notifications, calendar, notes, the screen), sends nothing,
opens no apps, and doesn't tell Gemini your usage habits. The phone stays locked.

## Permissions

Each permission is asked when a feature first needs it and can be refused: microphone (talking),
contacts, calendar, notification access, Accessibility (voice navigation and phone control), and
phone calls (only to start a call you confirmed by voice on a locked phone). JARVIS no longer
asks to display over other apps. You can turn any off in Android Settings at
any time. Uninstalling JARVIS deletes everything it kept on the phone.

## Contact

Questions or deletion requests: open an issue at github.com/h4harshill/jarvis-android, or write
to the contact address on the Play Store listing.

## Research and code writing (0.3.0)

`web_research`, `write_code` and `write_prompt` send your question or task to Google Gemini with your own API key (research uses Google Search grounding), and nothing else. Files they create stay in JARVIS's private projects/prompts folders on the phone; the text is also copied to the clipboard. Power control (screen off, restart) sends nothing anywhere.
