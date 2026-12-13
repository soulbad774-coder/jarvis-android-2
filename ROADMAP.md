# Roadmap: the 60-feature vision

Status: **Built** (in the app, tests where logic is pure) · **Partial** (a real slice exists) · **Next** (sensible next step) · **Needs a server/hardware** · **Won't** (deliberately not built).

| # | Feature | Status | Notes |
|---|---|---|---|
| 1 | Advanced AI brain | Built | Gemini Live with your key; reasoning prompt v10 |
| 2 | Always-on "Hey JARVIS" | Partial | Wake word was removed earlier for battery/privacy; tap-to-talk and assistant long-press remain |
| 3 | Natural voice engine | Partial | Gemini voices; pitch/speed controls are Next |
| 4 | Complete voice control | Built | stop / mute / pause / sleep commands exist |
| 5 | Full phone control | Partial | volume, torch, battery, media, screen off, power menu; brightness/settings are Next (need new system permissions) |
| 6 | Hands-free app control | Built | numbers, tap, scroll, type via Accessibility |
| 7 | Memory and personalization | Built | smarter recall, updates, staleness (this release) |
| 8 | Productivity manager | Partial | alarms, timers, reminders, calendar; tasks and daily planning are Next |
| 9 | File manager | Next | needs storage-access design |
| 10 | Developer studio | Partial | `write_code` and `write_prompt` save to a projects folder; preview/edit/run are Next |
| 11 | Image and document intelligence | Partial | screen "tap by sight" uses vision; OCR/PDF reading is Next |
| 12 | Autonomous agent | Partial | multi-step tools, loop guard, recovery hints |
| 13 | Google ecosystem | Partial | Calendar, Contacts via phone; Gmail/Drive APIs need OAuth setup |
| 14 | WhatsApp | Partial | notifications, replies with confirmation; no reading of chat history (Android doesn't allow it) |
| 15 | GitHub | Next | needs a token flow and secure storage |
| 16 | Vercel / deployment | Next | same |
| 17 | Connectors and plugins | Next | |
| 18 | Multi-app automation | Partial | routines, step runner |
| 19 | Security and privacy | Partial | encrypted key vault, risk gates; app PIN/biometric lock is Next |
| 20 | Offline + online, own key | Built | |
| 21 | Multi-agent system | Next | |
| 22 | Self-learning | Partial | learns phrases and habits on the phone |
| 23 | Notification intelligence | Built | triage, scam check, urgency (this release) |
| 24 | Real-time web research | Built | `web_research`, in-app, with sources |
| 25 | Smart home | Needs a server/hardware | |
| 26 | Remote PC control | Needs a server/hardware | |
| 27 | Live camera intelligence | Next | Gemini Live supports video; needs camera UI |
| 28 | Live screen intelligence | Built | `ui_read`, tap by sight |
| 29 | Location-aware assistant | Next | |
| 30 | Navigation | Next | |
| 31 | Emergency assistant | Next | |
| 32 | Knowledge database | Next | |
| 33 | Advanced search | Next | |
| 34 | Backup and restore | Next | currently excluded from Android backup on purpose |
| 35 | Custom voice commands | Partial | routines and learned phrases |
| 36 | Proactive assistant | Partial | habit suggestions (this release) |
| 37 | Task scheduling | Needs a server/hardware | needs WorkManager UI |
| 38 | Holographic interface | Next | UI work |
| 39 | System health monitor | Next | |
| 40 | Activity and audit center | Partial | Activity screen exists |
| 41–60 | Mission control, collaboration, self-repair, coding engineer, app builder, device ecosystem, digital twin, prediction, cybersecurity center, workflow designer, research lab, 3D lab, knowledge graph, continuity, resource manager, mission memory | Next | Each needs its own design; none is started |
| — | Paying through payment apps, entering PIN/OTP, unlocking with a code, "unfiltered" mode | **Won't** | One planted message or misheard word could move money or open the phone. JARVIS prepares up to the last step; you pay and unlock. |
