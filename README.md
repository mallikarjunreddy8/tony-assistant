# Tony – free Android voice assistant

Tony is a new voice assistant app, separate from JARVIS (package `com.tony.assistant`, so both can be installed together).
It is 100% free: no paid API, no account.

Ready-made APK: `Tony-debug.apk` (about 51 MB, ARM64 phones, Android 8+). Built for Redmi Note 14 Pro+ / Android 16 / HyperOS 3.

## Works like Gemini: pop-up over any app

Make Tony the **default digital assistant**: Tony → ⚙ → "Make Tony the default assistant", or Settings → Apps → Default apps → Digital assistant app → Tony.
Then say **"Tony"** (hands-free must be on) or **long-press the power button**. A small pill appears at the top of the screen (like the music pill) over whatever app you are in: mic button, one line of what you said, one line of the answer, a dot that pulses while listening, and "T" to open the full app. It listens, does the job and closes.
Voice typing in other apps keeps using Google's recognizer.

## Live conversation (like Gemini Live)

After each answer Tony keeps listening, so you can give several instructions for one task without saying "Tony" again:
"open WhatsApp" → "tap Chintu" → "type I'm coming" → "send it" → **"done"**.
When an app opens or Tony taps something, the panel steps aside and comes back by itself. The conversation ends when you say **done, bye, stop or that's all**, tap outside the panel, or stay quiet twice. Turn it off in ⚙ → Live conversation.

## Conversation

- Say things your own way: when Tony's rules don't understand, one AI call turns it into Tony's commands
  ("I need some light" → flashlight on, "now switch it off" → off, "ping Ravi on WhatsApp that I'm late" → WhatsApp message),
  hands real phone tasks to the screen agent, or simply chats back. Live facts (weather, time, battery) always come from the real source, never guessed.
- One memory for the panel, lock screen and app (last 12 turns, kept after restarts): follow-ups like "and tomorrow?", "tell me more".
- "call him", "message her", "call back" use the last person you called or messaged.
- Replies in your language (Hindi, Telugu, Tamil...) with a matching voice. "talk in Telugu" also makes Tony listen in Telugu; "speak in English" switches back.
- "answer the call on speaker", "video call Chintu", "audio call Ravi", "end call", "mute the call", "switch camera".

## Messages and calls, hands-free

Turn on **notification access** for Tony (Setup checklist → "Read messages & announce calls").
- "read my messages", "read my WhatsApp messages", "messages from Ravi", "what did Amma say" → read aloud (last 5).
  Then "reply I'm on my way" → "Reply to Ravi: I'm on my way. Send it?" → yes → sent through the notification's own reply button.
  Also "reply to Ravi saying ...". Message texts are never stored in Tony's AI memory or sent to the AI.
- Incoming calls ring normally (call announcing is off by default; it can be turned on in ⚙). Say "Tony, answer the call", "Tony, answer on speaker" or "Tony, decline".
- **During a call** (handled offline, silently, because Android blocks Google speech in calls): "**Tony speaker**", "**Tony speaker off**",
  "**Tony mute**", "**Tony mute off**", "**Tony end call**" – tested: "Tony speaker" worked in a real call.
- WhatsApp video / audio calls: Tony opens the chat and presses WhatsApp's own call button (WhatsApp ignores its direct call shortcut from other apps) – tested: the call screen started.
- If Tony asked something (like "Who should I send it to?") and you say a new command instead ("audio call Chintu"), Tony drops the question and does the new command.

## Writing letters, emails and PDFs (step by step)

- "write a leave letter to my manager for two days because of fever" → Tony writes it (Gemini) → then say:
  **read it**, **make it shorter / more formal / add that I'll be back Monday**, **make a PDF**, **email it to Ravi**,
  **send it on WhatsApp to Chintu**, **send it as SMS to Amma**, **share it**, **copy it**, or **done**.
- "email Ravi about tomorrow's meeting" → Tony writes the subject and email, opens Gmail filled in, asks "Should I send it?".
- "make a PDF" → Tony asks what to write. You dictate it (works **without** the AI too). The PDF is saved in **Downloads/Tony** and opened.
  "make a PDF of my notes" and "make a PDF about solar energy" (AI-written) also work.

## Daily basics

"stop the alarm", "snooze", "cancel the timer", "brightness 50 percent", "make the screen darker", "set volume to 40 percent",
"turn on do not disturb", "silent mode", "put the phone on vibrate", "open battery settings", "turn on hotspot / mobile data / location",
"show my photos", "add meeting with Ravi tomorrow at 5 pm", "read my notifications", "set destination to Nagpur", "stop navigation".
(Brightness asks once for "Modify system settings"; Do Not Disturb and silent mode ask once for "Do Not Disturb access".)

## Alarms and timers

- "set an alarm for 6:30 am", "wake me up at 5 every weekday", "alarm at 7 on Monday and Wednesday", "set an alarm called gym at 6 am every day"
- "turn off the 6:30 alarm", "turn off all alarms", "cancel my alarm" (the next one), "turn on the 6 am alarm", "enable all alarms"
- "set a timer for 10 minutes", "cancel the timer", "stop the alarm" / "snooze" while one rings

Turning a saved alarm on or off uses screen control: Tony opens the alarm list and flips that alarm's switch, and answers
"turn off this repeating alarm" when the clock asks. Without screen control, Tony opens the list for you.

## Google Maps by voice

- "set navigation from Saloora to Nizamabad", "navigate to Hyderabad via Armoor avoiding tolls", "directions to Nagpur by bus"
- Then change the trip by voice: "add a stop at Armoor", "remove the stop", "change the destination to Karimnagar",
  "start from Bodhan", "avoid highways", "what are my stops", "start navigation", "stop navigation".

## Any installed app

- "open <app>" for every app on the phone (Tony reads the app list, and fuzzy-matches names).
- "search shoes on Amazon", "search biryani on Swiggy": opens the app's own search where it has one.
- "open <app> and <task>" ("open Clock and tell me the world clock cities", "open Swiggy and search for pizza"):
  Tony opens the app and the screen agent does the rest inside it.
- "install Instagram" (opens it in Play Store), "uninstall <app>" (Android asks you to confirm), "app info for WhatsApp".
- "what is my Android version", "how much storage is left", "which phone is this": answered exactly from the phone.

## Updates

Tony checks GitHub Releases every 6 hours and when you open it; a new version installs after one tap.
Tony ⚙ → "Check for updates" checks right away. Say "check for updates" to Tony to do the same.

## AI agent mode: any task, in any app

For tasks Tony has no built-in command for ("open Instagram and like the first post", "find the cheapest flight to Delhi on MakeMyTrip"),
Tony can work like an agent. It reads the screen, asks Google Gemini for the next step, then taps, types or scrolls, and repeats until the task is done (up to 15 steps).
- Needs **screen control** on and a **free Gemini API key** (Tony ⚙ → "Get a free key" → paste it in).
- Before anything that sends, pays, buys, orders, deletes, posts or calls, Tony **always asks you first** ("Should I tap Send?"). This check is in Tony's code, not left to the AI.
- If information is missing, Tony asks ("Which date?") and continues with your answer. Say "stop" to cancel.
- Without a key, Tony only does what its built-in commands understand. For anything else it asks you to say it another way.
- The screen contents of each step (button names and text) are sent to Google's Gemini service while the agent works.

## Only my voice

Tony ⚙ → "Teach Tony my voice" (or Setup checklist → Only my voice): say "Tony" 5 times. Tony keeps a voice fingerprint **on the phone only**
(offline Vosk speaker model, `assets/vosk-spk.zip`, Apache-2.0) and then opens only for your voice. Strictness slider in ⚙ if it ignores you or
accepts others. Not a security lock: a recording of your voice could fool it; private actions still need unlocking on the lock screen.

## Lock screen (like Siri)

Say "Tony" or hold the power button on the lock screen. Tony's panel appears over the lock screen.
- Works without unlocking: time, weather, alarms, timers, flashlight, music controls, calculator, questions, **phone calls**, and **SMS**. For SMS, Tony reads it back, asks "Send it?", and sends it on yes.
- Asks you to unlock first, then continues: WhatsApp, email, notes, opening apps, screen control.
- Turn off "Calls and SMS on lock screen" in ⚙ if you want unlocking for those too.

## Screen control

Turn on **Tony screen control** (⚙ → Turn on screen control → Accessibility). If Android says "restricted setting": App info → ⋮ → **Allow restricted settings**, then try again.
Then: "tap send", "click Chintu", "scroll down", "type hello", "go back", "go home", "recent apps", "open notifications", "take a screenshot", "lock the phone", "read the screen".
After a WhatsApp, SMS or Gmail message is ready, Tony asks **"Should I send it?"** and presses Send when you say yes. For WhatsApp calls "on speaker", Tony also presses the speaker button.

## What Tony can do

You can say **several things in one sentence**: "turn on the flashlight and call Amma then set a timer for 5 minutes".
When something is missing, **Tony asks** ("What should I write?", "Which city are you in?") and listens for your answer. Say "cancel" to stop.

| Say (or type) | What happens |
|---|---|
| "open YouTube", "just see my inbox in Gmail" | Opens any installed app (fuzzy name match). Not installed → Play Store search |
| "call Amma", "call Chintu on speaker" | Calls a contact or number directly; "on speaker" starts the call on loudspeaker |
| "open WhatsApp and call Chintu", "video call Ravi on WhatsApp" | WhatsApp voice / video call |
| "message Ravi saying I'm late", "text mom" → *"What should I say to Mom?"* | Messages app with the text typed – **you press Send** |
| "open WhatsApp and message Chintu say hello", "send hello to Chintu on WhatsApp" | WhatsApp chat with the text typed – **you press Send** |
| "open Gmail and compose a mail to Priya" → subject? → message? | Gmail compose filled in – **you press Send**. Spell addresses as "ravi at gmail dot com" |
| "what's the weather", "weather in Hyderabad tomorrow", "will it rain" | Free forecast (Open-Meteo). Tony asks your city once and remembers it |
| "navigate to Charminar", "find petrol pump near me" | Google Maps navigation / nearby places |
| "remind me to call Amma at 5 pm", "remind me in 10 minutes to drink water" | Reminder in the Clock app (alarm / timer with your message) |
| "note buy milk", "read my notes", "clear my notes" | Notes kept inside Tony |
| "what is 15 percent of 2000", "25 times 4", "square root of 144" | Calculator |
| "translate good morning to Hindi", "how do you say thank you in Telugu" | Google Translate |
| "take a selfie", "take a photo" | Camera (front camera for selfie) |
| "today's news", "flip a coin", "roll a dice" | Headlines and small fun |
| "open Spotify and play music", "play Believer on Spotify", "play Telugu songs on JioSaavn" | Music apps: Spotify, YouTube Music, JioSaavn, Gaana, Wynk, Amazon Music |
| "pause", "resume", "next song", "previous song" | Controls whatever is playing |
| "turn on the flashlight", "volume up", "mute" | Phone controls |
| "set an alarm for 6:30 am", "set a timer for 5 minutes" | Clock app |
| "turn on Wi-Fi", "bluetooth" | Opens the Wi-Fi / Bluetooth panel (Android does not let apps switch them silently) |
| "battery", "what time is it", "what's the date" | Answers directly |
| "play Believer", "search cricket score" | YouTube / Google |
| Any other question: "who is APJ Abdul Kalam" | Free answer from Wikipedia. With a free Gemini key: real AI chat |

## Install on the phone

**Easiest:** after installing, Tony opens a **Setup checklist** (also in ⚙ → "Setup checklist"). It shows ✓ / ✗ for: permissions, default assistant,
screen control, hands-free, battery, Xiaomi Autostart, display over other apps, brightness, Do Not Disturb, and the AI keys – with one button to fix each.


1. Copy `Tony-debug.apk` to the phone and open it (allow "Install unknown apps"), **or** with USB debugging on ("Install via USB" must be enabled in Developer options on Xiaomi):
   ```powershell
   adb install -r Tony-debug.apk
   ```
2. Open Tony and allow Microphone, Contacts, Phone and Notifications.
3. Speech recognition uses Google's speech service (already on HyperOS global ROMs).

### Hands-free "Tony" on HyperOS (important)

Open Tony → ⚙ settings → turn on **Hands-free**, then:
- Make Tony the **default digital assistant** (see above). This is the best option because it needs no pop-up permission.
- **App permissions / Autostart / pop-ups** → turn on **Autostart**.
- **Battery** → Tony → **No restrictions**.
- In Recent apps, pull down on Tony's card to **lock** it.
- After reinstalling Tony or rebooting the phone, open Tony once so the listener starts again.

### Smarter chat (optional, still free)

Tony → ⚙ → "Get a free key", which opens Google AI Studio. Create an API key and paste it in. Default model: `gemini-3.5-flash-lite` (if Google retires a model, Tony switches to the one Google names). If Google renames its models, type the new name in the Model box. Without a key, Tony uses Wikipedia.

## Build it yourself

Needs JDK 17+ and Android SDK 35 (set `sdk.dir` in `local.properties` to your Android SDK folder). Open the `new-assistant` folder in Android Studio, or run:
```powershell
.\gradlew.bat assembleDebug
```
The APK is written to `app\build\outputs\apk\debug\app-debug.apk`. If OneDrive locks build files, set `$env:TONY_BUILD="C:\temp\tony-build"` first.

PC tests for the command parser (no phone needed):
```powershell
powershell -ExecutionPolicy Bypass -File tests\run-tests.ps1
```

## Code map

- `Parser.java` – words → commands, splitting multi-step sentences, calculator (pure Java, tested by `tests/Checks.java`)
- `Match.java` – fuzzy app / contact name matching
- `Actions.java` – does each phone action, asks follow-up questions, returns what to say
- `Runner.java` – runs the steps in order and routes your answers to Tony's questions
- `Brain.java` – free answers: Gemini (optional key) → Wikipedia → Google search
- `Weather.java` – free weather from Open-Meteo
- `TonyInteractionService` / `TonySessionService` / `TonySession` – default-assistant role and the pop-up panel
- `TonyRecognitionService` – required for assistants; forwards to Google's speech recognizer
- `ScreenService.java` – screen control (Accessibility): tap, scroll, type, back/home, screenshot, read screen
- `LockActivity.java` – Tony's panel on the lock screen; asks to unlock for private actions
- `WakeService.java` – offline "Tony" wake word (Vosk small English model in `assets/vosk-small-en.zip`, Apache-2.0)
- `MainActivity.java` – chat screen and settings; `Voice.java` – shared text-to-speech; `Speech.java` – picks Google's recognizer

## Testing status

**Tested on PC**
- `gradlew assembleDebug` builds `Tony-debug.apk`. Android lint: 0 errors (only warnings such as hard-coded strings).
- 302 parser checks pass (alarms on/off/repeat/labels, Maps routes and stops, app search/install, "it" in multi-step sentences, phone facts, and more): commands, multi-step sentences, WhatsApp and speaker calls, email, reminders, weather, maps, notes, calculator, translate, music apps, screen control, and goodbye words, misheard "tab"/"t a p" for tap, and close-button words ("wrong mark", "cross", "X").

**Tested on the Redmi Note 14 Pro+ (Android 16)**
- Tony is set as the default assistant. The pop-up panel opened over the home screen, listened, and closed by itself.
- Saying "Tony" from the home screen opened the panel. The user's own voice test, seen in the log and on the screen.
- Typed over USB, all worked: time, battery, joke, flashlight, Wikipedia answer, "what time is it and how much battery then turn on the flashlight" (all 3 steps), "just see my inbox in Gmail" (opened Gmail), 15 percent of 2000, coin, add/read/clear notes with the yes/no question, the email conversation (who, then subject, then message, then cancel), reminder conversation, and weather in Hyderabad.

- Lock-screen panel: seen working on the phone (the user called a number and asked for "SBI customer care" while locked).
- Screen control on the phone: "open WhatsApp then tap Chintu" opened Chintu's chat; "go home then tap Chrome" went home and tapped Chrome (Chrome opened); "go home then scroll right" ran without errors.
- Logs show what Tony heard (`adb logcat -s Tony`), which helps find misunderstood phrases.
- Version 1.3 on phone 1 (Dec 17): set a daily alarm with a label at 4:44; "turn off the 4:44 am alarm" switched off both alarms at that time
  (and answered the "repeating alarm" question); "turn on the 4:44 am alarm" switched it back on; set and cancelled a 7-minute timer;
  "open Clock and tell me which cities are in the world clock" (the agent read them off the screen); "open Settings and find the Android version"
  ("Android 16"); "how much storage is left"; "turn on the flashlight and then turn it off"; "open YouTube and search lofi music".
  Earlier: camera photos, Maps route with a stop and "avoid tolls", WhatsApp audio/video call screens, speaker on during a normal call, "check for updates".

**Not tested yet (please try by voice)**
- The "Should I send it?" step (it would message a real contact), Spotify playback, live conversation across apps, direct SMS on the lock screen.
- Real calls, speaker calls, WhatsApp calls and messages to your contacts. I didn't call or message anyone.
- Gmail compose opening with everything filled in (the test was cancelled before this step), navigation, selfie, translate, and reminders that actually ring.
- How HyperOS treats the background listener over many hours. Gemini answers (no key).

## Known limits
- English commands only.
- Wi-Fi and Bluetooth cannot be switched silently by apps (Android rule), so Tony opens the panel instead.
- WhatsApp calls cannot be switched to speaker by Tony. Tap the speaker button in WhatsApp.
- Messages and emails are never sent without you: Tony asks "Should I send it?", and only your "yes" or "send message" presses Send.
  The voice "send message" step was not tested on the phone (it would message a real contact).
- Alarm on/off and timer cancel were tested on Xiaomi's Clock app. Other clock apps may label their buttons differently.

## Working 24/7

- **AI busy?** Google's free Gemini models are sometimes overloaded ("503 high demand"); free users are served last.
  Tony then tries other Gemini models, and – if you add a free **Groq** key (⚙ → "Get a free Groq key", console.groq.com) –
  switches to Groq. For 5 minutes after Gemini was busy, Tony asks Groq first so you don't wait.
  With only Gemini, Tony says "The AI is busy right now, please try again in a minute" (questions fall back to Wikipedia).
- **"Tony" listener:** a watchdog restarts it every 15 s if it ever stops. After an app update (and normally after a reboot)
  Android reconnects Tony as the default assistant and Tony starts the listener by itself – tested after an update.
  If Android refuses, a "Tap to start Tony" notification appears.
- **Speech errors** (like 11 "disconnected"): Tony reconnects and listens again quietly, up to 2 times; no error numbers are shown.
