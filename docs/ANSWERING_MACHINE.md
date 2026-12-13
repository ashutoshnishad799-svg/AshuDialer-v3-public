# Answering machine, full-screen dialer and floating bottom bar

## What changed

| Area | Change |
| --- | --- |
| Dialer button (round, green) | Opens the full-screen dialer (`ui/screens/FullScreenDialer.kt`). The small floating dialer card was removed from `FloatingWindows.kt`. |
| Bottom bar | `ui/components/BottomNav.kt` paints nothing behind the buttons. |
| Voicemail | New answering machine: `telecom/VoicemailEngine.kt` (timer, number rules, session), `VoiceRecorder.kt`, `VoicemailAudio.kt`, `VoicemailService.kt`, `VoicemailPlayer.kt`, `VoicemailNotifications.kt`; data in `data/VoicemailSettings.kt` and `data/VoicemailRepository.kt`; screens `ui/screens/VoicemailScreen.kt` and `VoicemailInCallScreen.kt`. |
| Hooks | `PixelInCallService` (timer, state changes, disconnect), `InCallActivity` (answering-machine overlay), `RecentsScreen` (play chip), `MainActivity` (notification tap -> Voicemail). |

## How a call is handled

1. A call rings -> `VoicemailEngine.onIncomingCall` starts the "pick up after" timer.
2. The timer fires and the call still rings, it is the only call, and the "whose calls" rule says yes -> `call.answer(AUDIO_ONLY)`.
3. The call becomes active -> a `VoicemailSession` thread: loudspeaker on + un-mute + call volume up, greeting, beep, recording
   (16 kHz mono WAV, ends on silence / hang-up / the longest length).
4. The session hangs up, saves the WAV in `files/voicemail/`, fixes the system call-log row to MISSED (falls back to adding a
   MISSED row to Recents), and posts the notifications.

## Limits worth knowing

* Android has no public way to put sound INTO a phone call. The greeting is played through the loudspeaker and the phone's own
  microphone carries it to the caller; the caller's voice is recorded from the loudspeaker through the microphone. Quality and
  reliability depend on the phone (some phones block microphone access during a call; the app then reports it on the
  Voicemail > Messages page instead of saving an empty message).
* The spoken greeting needs a text-to-speech engine with English voices (Google Speech Services on most phones). "Woman" / "Man"
  pick a voice whose name says so, or else shift the pitch; the "More voices" list lets you choose and hear any installed voice.
* If the carrier's own voicemail answers before the chosen time, pick a shorter "Pick up after" time.

## Manual test checklist

1. Voicemail > Setup > switch ON (allow the microphone) > Greeting > "Hear it".
2. From another phone call this one and do not answer: after the chosen time the greeting should play on the loudspeaker.
3. Speak after the beep, then hang up: Voicemail > Messages shows the message; Recents shows a "Voicemail" chip on the missed call.
4. Try "Only selected numbers" with the other phone's number in / out of the list.
5. While the machine talks, tap "Pick up" on the call screen: you should be talking to the caller normally.
