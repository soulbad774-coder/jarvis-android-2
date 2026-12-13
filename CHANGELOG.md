# Changelog

## 0.3.0

**Smarter memory**
- Recall understands word forms, synonyms and Hinglish ("gaadi kahan khadi hai" finds "Parked on level 2"), tolerates spelling slips, and weighs rare words higher.
- A changed fact replaces the old one ("parked on level 3" replaces level 2; "shoe size 10" replaces 9); saying the same thing twice keeps one note.
- Where-it-is notes older than 3 days are flagged as possibly out of date when recalled; recall says how old each note is.
- "Forget" asks which note when two match equally, instead of guessing.

**Smarter offline commands**
- Hindi number words ("pachas percent", "paanch minute ka timer") and fractions ("dedh ghante", "aadha ghanta").
- Hindi clock idioms for alarms ("saade chhe baje", "sawa saat baje", "paune aath baje"); "wake me up at 6" / "6 baje utha dena" set an alarm.
- Cautious typo fixing for command words ("volumn", "flashlite", "batery", "alram").

**Proactive intelligence**
- Scam check for common Indian scams (fake KYC/bank alerts, "digital arrest", lottery and job lures, UPI collect tricks, look-alike links); never opens or repeats a link.
- Messages from people are ordered by urgency; urgent ones are marked and read first.
- Habit hints use a ±1 hour window and weekday/weekend history; `Habits.suggestion()` offers what you usually do around now.

**More reliable agent**
- Loop guard: notices repeated identical steps, back-and-forth loops, repeated failures and very long runs, and gives the model a short "coach" note to change approach or ask.
- Failed tools carry a plain recovery hint.
- Instructions v10: plan, verify each step, recall before answering personal questions, offer (never silently) to remember.

**New tools (use your own Gemini key, no browser, no other server)**
- `web_research`: Gemini searches Google itself and answers with source names.
- `write_code`: writes a file into the app's projects folder and copies it to the clipboard.
- `write_prompt`: turns a rough idea into a polished prompt.
- `power_control`: lock screen (one step); power off / restart need three confirmations (your request, your spoken "yes, restart", your tap on the Allow card), then the system power menu opens for your own finger. Not in the Play build.

**Kept on purpose:** JARVIS still never pays, types a PIN/password/OTP, or unlocks the phone with a code.
