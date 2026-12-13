# J.A.R.V.I.S. for Android

Voice assistant for Android. Developer: Ruhullah Hussain Dar.

> Status: work in progress. Not yet build- or device-tested.

## Added in this version
- "Boss" persona, English/Hinglish instructions
- Memory: permanent, normal, temporary (24 hours)
- Commands: torch, volume, brightness, DND, lock phone,
  screen on/off, power menu, find my phone
- Voice unlock that asks for your PIN each time (not stored)
- 3D Skull Studio with 15 modes (needs internet)
- Floating "JARVIS AI" bubble
- Web search through Gemini (needs your API key)

## Planned
Connectors Hub, more overlays, HUD theme, wake word.

## Build
1. Keep `jarvis-master.zip` in the repo root.
2. Add `.github/workflows/android.yml`.
3. Push to `main`. The APK appears under Releases if the build passes.

## Setup on phone
Install the APK, add your Gemini API key, grant microphone
permission and turn on the Accessibility service.

## License
GPL-3.0. Based on JARVIS for Android, Copyright 2026 h4harshill.
See LICENSE and NOTICE inside the zip.
