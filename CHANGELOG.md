# Changelog

## 2.5.0 - HyperOS 3/4 style

- Optional HyperOS style calling and incoming call screens and app colours (Settings toggle).
- HyperOS island data added to call notifications.
- versionName 2.4.4 -> 2.5.0, versionCode 27 -> 28.

## 2.4.4 - HyperOS-style search, call banner, guides, flashable module artifact

- **Search like the stock HyperOS contacts search:** a name matches only from the START of a word. "as" finds Ashish, Ashu, Ashutosh
  (and "Rahul Ashok"), no longer Akash, Abhinash or Srivastava. The coloured part is the same start-of-word part. Numbers still match
  anywhere.
- **Dialer: typing digits also finds names**, like the stock dialer: 27 = "As..." (Ashu), 748 = "Sri..." on the keypad letters, from 2 digits.
- **Incoming call banner (HyperOS / MIUI):** on Android 12+ it was re-posted twice a second for an avatar animation that Android's call
  banner does not even have; HyperOS answered every re-post by collapsing and re-opening the pop-up. It is posted once now, with a round
  caller avatar, the number under the name, and a 2-minute safety timeout.
- **Guides:** Help & Support now starts with step-by-step guides (default phone app, voicemail voice, call recording, call banner /
  silent ringing on Xiaomi, voicemail not answering), each with buttons that open the right settings page or the app's Play Store /
  GitHub link (Speech Services by Google, Shizuku). The voicemail voice error opens the same guide.
- **GitHub artifact = the module itself.** The "AshuDialer-Module" download used to be a zip holding the module zip plus a loose Contacts
  APK. It now holds the module's own files at the top level (module.prop, customize.sh, system/, META-INF/), so the downloaded zip can
  be flashed as it is. The Contacts APK is a separate artifact (it is also inside the module).

## 2.4.3 - voicemail voice: works with any installed speech engine

- **"No voice could speak" fixed as far as the app can fix it.** The greeting is spoken by the phone's text-to-speech engine. If the phone's
  default engine will not start, or cannot speak the greeting (typical on Xiaomi HyperOS phones whose default engine only knows
  Chinese), the app now tries every other installed engine, Google's "Speech Recognition & Synthesis" first. If there is none, a
  dialog explains what to install and has an **Open Play Store** button (`com.google.android.tts`) and a **TTS settings** button,
  instead of a cut-off toast. "My own voice" (a recorded greeting) always works without any engine.

## 2.4.2 - own mount layer, new intro, Contacts selection, dialer fixes

- **Module: no metamodule needed.** New `ashu_mount.sh` runs at boot (before Android scans for apps). KernelSU / APatch used to place
  module files only with a separate metamodule (meta-overlayfs, Mountify); without one the module's system apps were missing, so the
  app never became a privileged system app and call recording kept asking for Shizuku. The script overlays only this module's
  directories, falls back to a small ext4 image like meta-overlayfs does, skips anything already in place (Magisk / a metamodule),
  and writes its result to `/data/local/tmp/ashu_mount.state` (shown in the Web UI; the log is included in "Collect log").
- **Dialer layout bug:** the keypad had floated to the middle of the screen with an empty bottom half. The number is at the top, the
  suggestions sit right under it, and the keypad is back at the bottom edge (a little lifted).
- **Dialer smoothness:** the per-contact number clean-up that ran on the UI thread whenever the list changed now runs in the background.
- **Contacts:** long-press a contact to select; then tap to add or remove, **All / None**, **Share** (one vCard file for all selected)
  and **Delete** (with a confirmation). Back leaves selection mode.
- **New first onboarding page:** one calm entrance that plays once and then stays perfectly still (icon rises and settles, a fine
  ring of dots draws itself around it, name and tagline fade up; light and dark themes). No sound, no looping animation.

## 2.4.1 - smaller dialer, redrawn Contacts icon

- **Ashu Dialer is about 6.5 MB smaller (arm64-v8a only).** The 32-bit copy of the WebRTC library was the second biggest thing in the
  APK. On a 32-bit-only phone the app still installs; only in-app video / voice calling is unavailable (it fails the call
  instead of crashing the app). The Contacts app does not use native code, so it is not affected.
- **Ashu Contacts icon redrawn:** an address-book card centred in the safe zone (nothing is cut by a round or squircle mask), the
  person centred on the card, a soft shadow, index tabs attached to the edge, and a matching themed icon for Android 13+.

## 2.4.0 - silent voicemail without root, voice models, new dialer layout, Contacts polish

- **Ashu Contacts size (37 MB -> a few MB):** the 37 MB came from `classes.dex` = 32 MB, i.e. the whole `material-icons-extended`
  library (only 3 icons of it were used) with R8 switched off. The library is gone (the 3 icons are drawn in `ContactIcons.kt`), R8 +
  resource shrinking stay on, CI prints the Contacts APK size, warns above 15 MB, and rebuilds without shrinking if R8 ever fails.
- **Build fix:** `ShizukuMessageRecorder` used two capture properties the app module could not see in CI
  (`soundFramesCaptured`, `lastFrameBytes`) and the release build stopped there. It now uses only the long-standing capture API.
- **Dialer suggestions:** the contact panel no longer runs edge to edge (the avatar and the call button were cut at the screen
  edges) and it appears with a fade + small zoom instead of sliding up from the bottom.
- **Call recording setup with the module:** when the module is flashed but not usable, the page says why (not detected /
  switched off in the module's Web UI / reboot needed) instead of only asking for Shizuku.
- **Module Web UI:** new dark, card based design with a bottom tab bar (Configuration / Advanced).

- **Voicemail works SILENTLY without root (Shizuku).** The greeting plays on the loudspeaker so the caller hears it; then the
  phone drops to the earpiece at the lowest volume with the microphone off, and the caller's voice is recorded straight from the
  call (Shizuku, or the module when it is installed). You no longer hear the caller. If a silent capture does not work on a phone,
  the message is recorded through the loudspeaker as before, so it is never lost. The machine now answers whenever a silent way
  to record exists, even if "Basic loudspeaker mode" is off.
- **The normal call recorder stays out of a call the answering machine has answered** (two captures of one call could break each
  other); it records as usual the moment you pick up.
- **New voicemail call screen:** a "Voicemail recording..." chip with a blinking dot at the top, a steady count-up timer (it no
  longer jumps back), a live sound wave plus a thin progress line that only moves forward, a line that says whether the phone is
  silent, and two different buttons: a green **Accept call** and a red outlined **Decline**. Picking up gives you the call volume
  back at once and the call is recorded like any other call.
- Longest message is now 2 minutes by default (it was 1 minute; a phone that still has the old default gets the new one once).
- **Voices:** the man's voice works now (Google voices carry no "male" in their name; the app knows the Google / Samsung voice
  codes). New **Voice models** (Deep man, Calm man, Clear man, Young man, Newsreader, Warm / Clear / Bright / Calm woman,
  Newsreader (woman), Robot) - tap one to use and hear it. Greeting text written in Hindi (Devanagari) is read by a Hindi voice.
- **Call recording setup** shows the real state: when recording works through the module, the Shizuku steps show as done
  ("not needed") and the header says "Ready to record". Shizuku detection also checks every package name Shizuku ships under.
- **Full-screen dialer:** the typed number is at the TOP, the keys sit right under it (a little higher), the suggestions use the
  room below the call button. A long number now shrinks to fit instead of being cut at the left / right edge.
- **Search:** the typed part of a name is always clearly coloured (a vivid orange on grey / black themes).
- **Opening animation + sound:** the first onboarding page now has a short, loud entrance (logo hit, shock rings, sparks, a quick
  shake, a thump, letter-by-letter title) with a synthesized boom. Silent / vibrate mode and "Animation speed: Off" stay silent.
- **Fix (Xiaomi HyperOS / MIUI): an incoming call vibrated only once and its notification arrived silently, without popping up.**
  Two causes, two fixes. (1) The incoming-call notification channel was completely silent, and HyperOS files such a channel under
  "Silent notifications" (no pop-up, no sound). It is now a NEW channel (`incoming_call_channel_v2`; the old one is removed) with
  a silent 0.25 s sound and a 1 ms vibration: nobody can hear or feel them, but the phone treats the call as an urgent alert and
  pops it up. (2) New `IncomingRinger`: 1.5 s after a call starts ringing it asks the audio system whether a ringtone is really
  playing. If it is, it does nothing (a normal phone never rings twice). If it is not, the app rings by itself - the phone's
  ringtone on a loop and the call's vibration pattern repeating - until the call is answered or ends, or a volume / power button
  is pressed. It obeys silent mode (nothing), vibrate mode (vibration only) and Do Not Disturb (nothing).
  If the pop-up still does not show on a phone: Settings > Apps > Ashu Phone > Notifications > Incoming calls > turn on
  "Floating notifications" and "Lock screen".
- **Ashu Contacts 1.1.0:** the launcher name is just "Contacts"; a new icon (with a themed icon for Android 13+); a much smaller APK
  (R8 + resource shrinking); the New contact page opens like a box growing out of the + button; a "Save to" choice (Google
  account or this phone only) with a message that says whether the contact syncs and is backed up; **Copy contact** and
  **Copy number**; "Already saved as ..." while you type a number; "Saved in ..." on the contact page.

## Unreleased - system-mode module, real voicemail, call recording without Shizuku, Ashu Contacts

- **New: `module/` - flashable Magisk / KernelSU / APatch module with a Web UI** (built by GitHub Actions, attached to every
  release as `AshuDialer-Module.zip`). It installs Ashu Dialer (and Ashu Contacts) as privileged system apps, grants the
  permissions, sets the default phone app and applies the runtime permissions. Inspired by how the AxionOS dialer module works.
- **Real voicemail (module mode).** The greeting is played INTO the call and the caller's voice is recorded straight from the
  call stream, so you hear nothing. Without the module the answering machine no longer answers on the loudspeaker unless you
  turn on "Basic loudspeaker mode" (Voicemail > Setup).
- **Call recording without Shizuku (module mode):** `PrivilegedRecordingService` records from the call stream to .m4a and saves
  it like every other recording.
- **My greetings:** keep several greetings (your own recordings or any audio file, e.g. a custom voice) and pick one; add, rename,
  delete, play.
- **Ashu Contacts:** a separate contacts app (`:contacts`, package `com.ashudialer.contacts`): list, search, favourites, contact page,
  add / edit / delete, share, handles "add to contacts" intents.
- Fix: the module also installs the app as an update, so it starts even when a root manager hides module mounts from apps.
- Fix: the Contacts app now signs with the same key as the dialer (its APK was missing from the module before).
- Call recording is turned on (and set to record every call) the first time the app runs in module mode.
- CI: the app is built on its own (`:app:assembleRelease`); Contacts and the module are optional steps that can never block a release.

## Unreleased - full-screen dialer, floating bottom buttons, built-in answering machine

- **The floating dialer window is gone.** The green round Dialer button above the bottom bar now opens a FULL-SCREEN dialer
  (the same keypad as the Dialer tab, with a close arrow and a Voicemail shortcut). The Recents round button is unchanged.
- **The bottom bar has no background any more** (no glass pill, border or shadow): the tab buttons float on the page. Only a very
  soft tint marks the selected tab. The system navigation bar was already transparent.
- **Answering machine (Voicemail > Setup).** When a call keeps ringing for the chosen time (10-30 s) and you do not answer or
  decline, the app picks it up, switches to the loudspeaker, plays an English greeting (a woman's or a man's voice reading your
  own text, any English voice from the list, or your own recording), plays a beep and records the caller's message. Then it hangs
  up, saves the message, turns the call into a MISSED call in the call log and shows "Missed call" + "New voicemail".
  - **Whose calls**: all numbers / only selected numbers / all except selected numbers / only numbers that are not saved
    contacts. Numbers can be typed or picked from contacts.
  - Messages (play, call back, delete, delete all) live in Voicemail > Messages, and a "Voicemail" play chip appears next to the
    missed call in Recents. The call screen shows what the machine is doing and has "Pick up" (take the call yourself) and "End".
  - It never answers while you are on another call. New permission: RECORD_AUDIO (asked only when you turn the machine on or
    record a greeting) and a short "microphone" foreground service while a message is recorded.
  - Carrier voicemail (SIM voicemail number, long-press 1) is unchanged and now sits on the "Carrier" page.

## 2.3.2 - 11 November 2026

- **Call recording: "cannot create the folder .../Android/data/<app>/cache" is fixed at the root.** On some ROMs the app is not
  allowed to create its own folder on shared storage, and the recording helper (scrcpy server) used to be placed there so the
  shell process could read it. Now, when the app cannot place it, the shell service (the Shizuku side) unpacks the helper straight
  from the app's own APK (which the shell can always read) into /data/local/tmp - the folder scrcpy itself uses - verifies its
  SHA-256 and runs it from there. No root, no manual `mkdir` / `chmod`. The root command from 2.3.1 is kept, but now runs once in
  the background (it can no longer delay the start of a recording) and only helps the next call use the normal folder.
- **First onboarding screen, minimal**: the app's own launcher icon (read from the installed app, so it is always the one on the
  home screen), "Ashu Phone" and one line. One soft fade-in, no other motion, no glow.
- Version 2.3.2 (versionCode 22).

## 2.3.1 - 9 November 2026  (fixes after testing 2.3.0)

- **In-app updater works again.** It asked Firebase's latest.json first and stopped there whenever that answered - and that file was
  stale ("1.7.0"), so every phone said "up to date" forever while newer releases sat on GitHub. It now asks Firebase AND GitHub and
  takes the newer. The GitHub repository is no longer hard-coded: CI passes it in (BuildConfig.UPDATE_REPO). public/latest.json was
  refreshed.
- **Google sign-in error 10**: it means the key this APK is signed with is not registered in Firebase. Account now has
  "Google sign-in error 10? Show signing fingerprint" with the SHA-1 / SHA-256 of the running app and Copy buttons, and the error
  message names the SHA-1. The GitHub workflow no longer prints the fingerprints in its (public) log: it writes them to
  signing-fingerprints.txt and attaches it to a DRAFT release, which only repository collaborators can see.
- **Dialer: suggestions no longer look cut off.** The list was as tall as the room it was given, so the next row showed as a thin
  hard-cut sliver; its height now snaps to whole rows.
- **Dialer: placing a call from the floating dialer no longer freezes it.** The call now starts a moment after the popup has
  folded away instead of at the same instant as the call screen came up.
- **Onboarding first screen redesigned**: plain left-aligned type, one real-looking recent-call row, no glow or pulsing rings (the
  background glow now fades in only after the first page).
- **Conference calls: "Manage call" list.** The host sees everyone on the call with each person's own hold / private / End call.
  When the network does not report who is inside a conference, the numbers that were merged are listed instead, with a note that
  only "End all" is possible then.
- **Recording graph is visible in dark mode** (it was fixed black).
- **Optional: Settings > Recording > "Show recording status in the call"** shows the recording bar for auto-recorded calls too
  (off by default, as before).
- **Recording helper file**: if the app cannot write into its own folder on shared storage (a ROM storage-permission problem), a
  rooted phone now runs the fix automatically (`mkdir -p` the app folders and `chmod -R 777`) and tries again; without root it is
  skipped.
- Version 2.3.1 (versionCode 21).

## 2.3.0 - 9 November 2026  (new search, Trash, copy contacts, call chip)

Modified edition of 2.2.0. Files changed since 2.2.0 are listed at the bottom (GPL section 5(a)).

### Search (Recents and Contacts)
- **The search bar is a button now.** Tapping it opens a full search screen that grows down from the top with one smooth motion
  (it follows the animation speed / off switch). The keyboard comes up after the motion.
- **Recent searches** are listed first, newest on top, each with a small **x** to remove just that one, and a small
  **Clear search history** at the top right. Recents and Contacts keep separate lists. They stay on the phone.
- **Mic button** in the bar and in the search screen: opens the phone's voice-input screen (no extra permission) and puts what
  was said in the field. A phone without a speech service shows a short message instead of failing.
- **Results while typing**: "su" already lists Suraj, Suran ... with their numbers, the typed part coloured and tinted, and the
  colour grows with every letter. Best matches (the name starts with it) come first. Words in any order work ("rai ritik").
- **Fixed: "Ritik Rai" hid "Ritik Rai 2".** Saved contacts used to be listed only when no recent call matched at all, so one
  matching call hid every other matching contact. Now every matching contact is a row, and one with no call reads
  **No recent call found**. Calls from unsaved numbers that match are rows too.

### Contacts
- **Edit button** at the top right of a contact (it was missing). It opens the phone's own contact editor; the list refreshes
  when it closes.
- **Sharing a contact is plain text now** - the name, then each number on its own line - which WhatsApp, SMS, Telegram and mail all
  take. (It used to send only a .vcf file with a type WhatsApp refuses.) A person with two numbers shares both. The old card is
  still there as **Share as contact card (.vcf)**. Sharing a number from a contact sends the name with it.
- **Delete contact** row at the bottom of a contact (asks first; says whether it goes to Trash).
- **Copy contacts** (More > Data & backup): choose where they are now (this phone, a Google account, a SIM, or a .vcf file) and
  where they should go, tick the contacts, then Copy or Move. Any place can also be saved as a .vcf file, and a .vcf file can be
  imported into the phone, a Google account or a SIM. Phone <-> Google copies every field (photo thumbnail too); a SIM keeps only
  a name and a number (long names are shortened); contacts already at the destination are skipped; Move removes from the old
  place only after everything arrived, and is not offered into a SIM. Needs no root - only the Contacts permission.
  Some phones do not let apps read or write the SIM; the screen says so instead of failing silently.

### Trash
- Deleted **contacts** (every field and the photo thumbnail) and deleted **calls** - from saved and from unsaved numbers, one call,
  one number, a selection, or the whole call log - stay in **Trash for 30 days** (More > Trash, or Settings > Trash).
- Filters: All / Contacts / Recent calls / Unsaved numbers. **Restore**, **Delete forever** and **Empty Trash**; each item shows the
  days left. Restoring a contact puts it back in its original account when that still exists; restoring calls writes them back
  into the call log.
- **Settings > Trash** (and the switch at the top of the Trash page) turns it off: deleting is permanent again and nothing new is
  kept. Trash has its own small database file, so the main call-log database is untouched.

### Calls
- **Status-bar call chip: the seconds no longer run while the call is still dialling.** Cause: Android's chip counts from the
  notification's `when` time, which defaults to "the moment it was built" - so it ticked from the second the call was placed even
  though the timer inside the notification was already off. `when` is 0 until the call connects (the chip shows only its icon) and
  the real connect time after. On Android 16+ the chip also says **Calling** until then. Settings > Calls > **Status bar call chip**
  turns the chip off (the call then uses the themed notification card).
- **Vibrate when a call connects** (one short buzz) and **when a call ends** (two short ones), both on by default, each switchable
  in Settings > Calls. No root and no extra permission; like every vibration it follows the phone's vibration / silent settings.

### Call Insights
- Tapping a bar of the Daily activity chart (or a day in the list) now **animates**: the day page grows in while the list shrinks
  back, and back reverses it. The list keeps its scroll position.
- The **day page** has more: longest and average call, **Calls by hour** (24 bars that grow in one after another) and **Who you
  spoke with**.

### Call recording (Shizuku)
- **"Couldn't prepare the recording helper file"**: the helper (scrcpy server) could not be put in place before recording. It now
  replaces a damaged / read-only leftover file, writes the new copy under a temporary name and moves it in only when it passes
  its checksum, and tries a second folder (the app's cache folder on shared storage) when the first one fails. If it still
  fails, the "Call not recorded" notification now says WHY in brackets (for example "the helper file is missing from this
  build", "cannot write ...", "did not pass its checksum") instead of just "Try again".
- Auto-record could be skipped when the call became active before the settings had loaded (the check ran once with the switch
  still "off"). It now re-checks when the settings arrive.

### Notes
- Version 2.3.0 (versionCode 20).
- Written without a compiler in reach: it has not been built or run yet. If Gradle reports an error, send the first error line.

### Files changed since 2.2.0
Changed: build.gradle.kts, AndroidManifest.xml, MainActivity.kt, InCallActivity.kt, ServerExtractor.kt, AppCallRecordingEngine.kt, AshuDialerApp.kt, MainViewModel.kt, ViewModelFactory.kt,
AppSettingsRepository.kt, SystemCallLogRepository.kt, CallLogRepository.kt, CallInsightsRepository.kt, ContactShareHelper.kt,
CallNotificationHelper.kt, PixelInCallService.kt, SearchHighlight.kt, RecentsScreen.kt, ContactsScreen.kt, ContactDetailScreen.kt,
CallInsightsScreen.kt, MoreScreen.kt, SettingsScreen.kt.
Added: SearchOverlay.kt, TrashScreen.kt, ContactTransferScreen.kt, TrashDatabase.kt, TrashRepository.kt, ContactTransferRepository.kt.

## 2.2.0 - 8 November 2026  (conference calls, floating dialer, search)

Modified edition of 2.1.0. Files changed since 2.1.0 are listed at the bottom (GPL section 5(a)).

### Conference calls
- **Merge** is a large button on the call screen and reads "Merging..." the moment it is tapped. When Telecom is not ready to
  join the two calls yet, the request is remembered and retried every 100 ms (up to 6 s) instead of being dropped.
- **Auto-merge**: after Add call, the new call is joined into the conference as soon as it answers (Personalize > Calls >
  Auto-merge added calls, on by default).
- **The people in the call** are listed in the middle of the screen: the saved name, or ONLY the number for someone who is not
  saved (a carrier-supplied name is no longer shown). Each person reads Talking or On hold. Per person: Hold / Resume (where the
  network allows it), Private and End call. Above the list: Add person, Hold all / Resume all and End all.
- The notification spells out the state: "Conference . 3 people" and "Conference on hold . 3 people".

### Calls
- **Hold** is a button in the main row (it used to be inside More). It lights up and reads "On hold" while the call is held, and
  the status under the name is a pulsing "On hold" badge instead of small grey text.
- **Missed-call notification icon**: the old one was a handset with a small up-right arrow, which at status-bar size looked
  like the in-call icon. It is the standard "phone missed" glyph now (hung-up handset with an arrow bracket).

### Dialer page and floating dialer
- **The Dialer tab opens the normal Dialer page**, in its own place - never a floating card. The page grows out of the bottom
  bar's Dialer tab with one quick spring and settles where the page normally is (leaving it, the page shrinks back into the
  tab); its number area, keys and call button arrive one after another. Personalize > Dialer > **Pop-up Dialer page** turns it
  off. The old "Open dialer as a floating window" switch is gone: the floating card now belongs to the round side button only.
- The round dialer button opens a **solid** card (no see-through glass) with one spring: it grows out of the button's own
  centre, the number, keys and call button arrive one after another, and it shrinks back into the button when closed. Dragging
  its handle down closes it. The page behind is only dimmed.
- It rests at about **half the screen** (number, keys, call) and grows upward by itself when contact suggestions appear; the
  dialer inside never re-flows while that happens. **Nothing scrolls any more**: the key size is solved from the room available,
  and a short phone gets a taller window.
- Personalize > Dialer: **Spring-open shortcut window** on/off and **Dialer animation speed** (Fast / Standard / Smooth; it
  applies to the Dialer page and to the card).
  Personalize > Motion & touch > Animation speed now reads Off / Smooth / Standard / Fast.
- The round shortcut buttons are solid (green for the dialer) with a soft shadow.

### Dialer
- The typed number sits lower. "Add to Contacts" and "Paste" moved up into the suggestions area, so the suggestions box is taller
  (two rows whenever the keys can stay comfortable).
- Contact suggestions are **one panel**: no divider lines, no border, edge to edge, with the top edge fading into the page.
  (Personalize > Dialer > wide suggestions is on by default now.)
- **Long press on the number**: Copy / Paste / Clear. A tap on it places the cursor to fix a digit. Paste keeps digits and + * #.
- **Frost Glass**: the thin light line along the top of glass panes is gone.

### Search
- In Recents and Contacts search, the part of the name or number that was typed is coloured (the cue shown in onboarding), and
  the number is shown on the result while searching.

### Personalize and Settings
- **Themes**: Emerald Night, Obsidian Gold, Midnight, Violet, Sunset and Rainbow are hidden until Personalize > Theme >
  "Show more colour themes" is on (they stay listed while one of them is the theme in use). Slate stays in the main list.
- **Frost / Liquid Glass lag**: Settings and Personalize cards use one flat translucent fill and a hairline instead of the full
  glass paint, so the long lists scroll smoothly.

### Notes
- Version 2.2.0 (versionCode 19).

### Files changed since 2.1.0
Changed: build.gradle.kts, MainActivity.kt, AppSettingsRepository.kt, CallNotificationHelper.kt, InCallActivity.kt,
PixelInCallService.kt, BottomNav.kt, FloatingWindows.kt, LiquidGlass.kt, ThemePicker.kt, CallScreen.kt, ContactsScreen.kt, DialerScreen.kt,
PersonalizeScreen.kt, RecentsScreen.kt, SettingsScreen.kt, DialerColors.kt, drawable/ic_missed_call_notification.xml.
Added: SearchHighlight.kt.

## 2.1.0 - 5 November 2026  (classic look, new icons, folder backups)

Modified edition of 2.0.1. Files changed since 2.0.1 are listed at the bottom (GPL section 5(a)).

### Fixed
- **Build**: the manifest and `MainActivity` named launcher icons (`ic_launcher_png`, `ic_launcher_contacts_png`) that did not
  exist in the project, so the app could not be built. The old icons are gone and replaced by the four new ones below.
- **Gradle wrapper**: `gradle-wrapper.properties` had a cut-off `distributionUrl`; it points at Gradle 8.7 again (CI regenerates the wrapper anyway).
- **Floating dialer window**: the contact suggestion at the top was cut off (its zone was 56dp, one row needs 70dp). The zone is
  80dp now, the typed number sits lower (at the bottom of its zone, next to the keys), the window is a little shorter (72% instead
  of 75%) and see-through: the page behind it (recent calls and their numbers) now shows, because the backdrop is 50% instead
  of 84%.
- **Dialer stutter while typing**: the suggestion box no longer pops in and out when digits flip between "matches" and "no
  matches" (it waits 260 ms before hiding), it fades and slides instead of scaling, and the number's font size changes smoothly.
- **Dialer / bottom bar sliding**: dragging a finger across the bottom bar used to SELECT every tab it passed (Dialer included),
  so pages and the Dialer window flashed open under the finger. The pill still follows the finger with a light tick, but the tab
  is chosen only when the finger lifts. Recent-call rows also need twice the usual sideways travel before they start to slide,
  so a slightly diagonal scroll no longer nudges them.
- **Frost Glass / Liquid Glass lag**: the aurora light behind glass is now painted once and stays still (it used to animate two
  full-screen layers forever); every glass pane is one translucent fill + one clean edge + one thin top highlight instead of
  a gradient sheen and a three-stop rim.
- **"Greeny" / cartoony look**: Frost Glass no longer ends in mint/lilac (cool pearl white instead, with a real hairline border);
  Liquid Glass uses steel blue and indigo instead of teal and violet; panes lost their coloured sheen; the floating button is a
  plain accent circle; the window corner is 24dp (was 30dp).
- **Call notification**: the card was a teal gradient with a glossy band, mint pills and a mint avatar ring. It is now a flat
  graphite or white card with one hairline, flat pills and a soft blue ring.
- **Xiaomi rows on AOSP**: "Xiaomi: ..." rows in Settings > Troubleshooting appeared on any Xiaomi / Redmi / POCO phone, even with
  AOSP or LineageOS. The ROM is detected now (MIUI/HyperOS system properties and build string), so those rows (lock screen, background
  windows, autostart, the stock-dialer tip) show only on MIUI / HyperOS. Full screen calls (Android 14+), Bluetooth headset audio
  and Battery are shown on every ROM. "Auto" call-notification style also keys off the ROM, not the phone brand.
- **Uploads that never used mobile data**: an upload queued while "Wi-Fi only" was ON kept waiting for Wi-Fi even after the switch
  was turned OFF (queued work keeps the rules it was queued with). Changing "Wi-Fi only" or "Only while charging" now queues the
  waiting uploads again with the new rules. A hint explains that a folder inside the Google Drive app is uploaded by the Drive app
  itself, which has its own Wi-Fi-only switch.
- **No "Phone" in the folder picker**: the picker now opens on Phone storage, and a help text explains "Show internal storage"
  (AOSP hides it) and how to make the folder.
- **Local Backup saved one loose file**: it now saves into a folder called "Ashu Phone Backups" inside a place you pick once, with
  the date in the file name, and remembers it (Change folder is one tap).
- **About**: credits are split into "code or groundwork in this app" (ShizuCallRecorder, Ever Dialer groundwork, scrcpy-server,
  Shizuku) and "ideas only, no code copied" (CallVault, JemRec), matching NOTICE.

### New
- **Four launcher icons** (Classic Blue, Graphite, Pearl, Keypad) as adaptive icons with a themed-icon layer, and a picker in
  Personalize > App icon. The old green icon and the separate Contacts icon are removed.
- **Long-press shortcuts** on the app icon: Dialer, Contacts, Recents.
- **Bottom bar order**: press a tab and slide it; the others glide aside while you drag, a live miniature of the bar follows, tabs
  show their icon and name, hidden tabs are dimmed. Arrow buttons for the selected tab. **Auto-save** switch (on by default); with
  it off you get Save order / Undo.
- **Notification look** (Personalize > Calls): Classic, Dark, Light, Themed, Slim.
- **Theme picker** is a set of live mini-previews with Light / Dark / Glass filters, animated selection and a hairline top pill.
- **Call Insights** has press feedback on chips and rows, bars that grow in, and cards that glide in one after another.
- **Onboarding** first page shows the app icon (slightly modified: orbit rings and a call dot).

### Notes
- Version 2.1.0 (versionCode 18).
- The aurora switch in Personalize is now "Background light" (still, no battery cost).

### Files changed since 2.0.1
Changed: AndroidManifest.xml, build.gradle.kts, MainActivity.kt, AppSettingsRepository.kt, CallNotificationHelper.kt,
OemPermissionHelper.kt, PixelInCallService.kt, AuroraBackground.kt, BottomNav.kt, FloatingWindows.kt, LiquidGlass.kt,
ThemePicker.kt, AboutScreen.kt, CallInsightsScreen.kt, DialerScreen.kt, LocalBackupScreen.kt, OnboardingScreen.kt,
PersonalizeScreen.kt, RecentsScreen.kt, RecordingCloudSection.kt, SettingsScreen.kt, DialerColors.kt, CloudSync.kt,
and the notification drawables (bg_notification_glass, _glass_light, _pill_neutral, _pill_active, _avatar, _avatar_ring_bright,
_avatar_ring_dim, _compact_on).
Added: values/shortcut_labels.xml, AppIconManager.kt, BackupFolder.kt, AppIconPicker.kt, NavOrderEditor.kt, xml/shortcuts.xml, the launcher / onboarding /
shortcut drawables and four adaptive icons (ic_launcher_classic, _graphite, _pearl, _keypad), bg_notification_*_light drawables.
Removed: the old launcher icons (ic_launcher*, ic_launcher_contacts*).

## 2.0.1 - 31 October 2026  (smoothness, calls and backup update)

Modified edition of 2.0.0. Files changed since 1.8.0 are listed at the bottom (GPL section 5(a)).

### Fixed
- **Build**: two private composables were both called `SectionLabel` in the same package (AboutScreen and SettingsScreen).
- **Lag everywhere**: glass surfaces used to be four stacked modifiers per card; they are now ONE cached draw pass. The
  Liquid Glass aurora is drawn once and only moved by the GPU (no per-frame redraw). The Recordings list no longer reads
  file sizes/dates on the main thread, broken files are not re-probed every time, entrance animations are lighter, and
  Personalize is a lazy list.
- **Swipe on a recent call** no longer fires while scrolling: it is a long, deliberate drag (about 70% of the screen
  width), speed does not matter, and vertical scrolling is untouched. A light tick and a growing icon show when it is armed.
- **Onboarding**: Skip sat under the status bar and Next under the gesture bar - both are now inset-aware.
- **Status bar / gesture bar** now follow the APP's theme on every screen (icons, the strip behind them, and the MIUI/HyperOS flag).
- **Stale "Incoming call" notification** after a call-waiting caller hung up, and the **wrong name** shown when a held call changed state.
- **Conference calls**: members were picked as "the call" (so one person's name showed). They are now ignored on their own.
  The screen now reacts instantly to merge offers and conference changes (the missing callbacks caused the long merge delay).
- **Add contact**: the Save bar is now a floating rounded bar with a pill button.
- **Telegram channel** link updated to https://t.me/ashuapks_07x.
- **Backup to Drive that "didn't reach Drive"**: the chosen folder was on the phone, not in Drive. The card now says which it is,
  warns when a phone folder is chosen, copies to phone folders immediately (no network needed), and has a Test button.

### New
- **Floating shortcut button** above the bottom bar: Dialer button on Recents, Recents button on the other tabs; tapping it grows
  a floating glass window out of the button over a dimmed empty backdrop. Optional: open the Dialer tab as that window, remove
  the Dialer or Recents tab from the bar (the Dialer then stays reachable from the button).
- **Bottom bar order** can be changed (arrows in Personalize) and Dialer / Recents can be hidden.
- **Dial pad layouts**: Classic, Compact, Glass card; **wide contact suggestions** (edge to edge); hold **0** for "+", hold **1** for voicemail.
- **Voicemail screen**: per SIM, shows the carrier's number, lets you type your own, Call voicemail, help text.
- **Conference calls**: Merge and Swap buttons on the call screen, a "Conference call (N)" title, and a Manage sheet (hold the
  conference, talk privately with one person, remove a person if you started the conference).
- **Call notification** redesign: labelled buttons (Speaker / Mute / End call), a live timer next to the status, "Conference call (N)" title;
  clearer red Missed call alert with Call back and Message. Personalize > Calls: Auto / System / Glass style - System lets
  Android show the green call chip in the status bar on phones that support it (Xiaomi keeps the glass card unless you choose System).
- **Backup**: "Google account" method (sign in once, recordings go to a "Ashu Phone Recordings" folder in your Drive, named with
  contact and date), "Folder / File manager" method, Test backup, status reasons ("Waiting for Wi-Fi"), a plain-language guide,
  a periodic sweep that retries anything missed.
- **Private Space**: recordings of a locked number are moved into Private Space automatically, like its history and contact.
- **Personalize** is live (sliders restyle the screen while you drag), has a rainbow colour slider with a shade slider, and the
  settings it promised now really apply (list spacing in Recents/Contacts, animation speed on every screen change).
- **Troubleshooting** only lists what the phone needs; Xiaomi/HyperOS rows (lock screen, autostart, battery, duplicate missed-call tip) only on Xiaomi.
- Onboarding pages 1 and 2 redesigned (glass tile with light sweep; smart search typing itself with a swipe demo).

### Version
- versionName 2.0.0 -> 2.0.1, versionCode 16 -> 17.
- New dependency for the Drive account method: `com.google.android.gms:play-services-auth:21.2.0` in module `appcalls`.

### Files added since 1.8.0
- `CHANGELOG.md`
- `app/src/main/java/com/ashudialer/app/telecom/VoicemailHelper.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/AshuMotion.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/AuroraBackground.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/FloatingWindows.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/PersonalizeScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingCloudSection.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingPlayerPanel.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingsHub.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingsHubParts.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/VoicemailScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/theme/AshuStyle.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/cloud/CloudCopyCore.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/cloud/CloudCopyWorker.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/cloud/CloudPrefs.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/cloud/CloudSync.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/cloud/DriveRestClient.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingMetaStore.kt`
- `docs/V2_PLAN_AND_STATUS.md`

### Files modified since 1.8.0
- `NOTICE`
- `README.md`
- `app/build.gradle.kts`
- `app/src/main/java/com/ashudialer/app/AshuDialerApp.kt`
- `app/src/main/java/com/ashudialer/app/MainActivity.kt`
- `app/src/main/java/com/ashudialer/app/data/AppSettingsRepository.kt`
- `app/src/main/java/com/ashudialer/app/telecom/CallNotificationHelper.kt`
- `app/src/main/java/com/ashudialer/app/telecom/InCallActivity.kt`
- `app/src/main/java/com/ashudialer/app/telecom/OemPermissionHelper.kt`
- `app/src/main/java/com/ashudialer/app/telecom/PixelInCallService.kt`
- `app/src/main/java/com/ashudialer/app/telecom/VideoCallActivity.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/AddCallDialog.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/Avatar.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/BottomNav.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/Haptics.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/LiquidGlass.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/AboutScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/AddContactScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/CallHistoryScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/CallScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/ContactDetailScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/ContactsScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/DialerScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/HelpFeedbackScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/MoreScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/OnboardingScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecentsScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingSettingsScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingsScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/UnknownNumberDetailScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/theme/DialerColors.kt`
- `app/src/main/java/com/ashudialer/app/ui/theme/Theme.kt`
- `app/src/main/java/com/ashudialer/app/viewmodel/MainViewModel.kt`
- `app/src/main/res/layout/notification_call_glass.xml`
- `appcalls/build.gradle.kts`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingForegroundService.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingLibrary.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingPrefs.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingStorage.kt`

## 2.0.0 - 30 October 2026  (the "Liquid Glass" update)

This is a modified edition of the previous release (1.8.0). The GPL asks that changed files are marked
with the date of change - the full list is at the bottom of this file.

### Fixed
- **Crash when searching Recents.** The contact suggestions under the Recents search box used a person's
  contact id as the list key, but the list has one row per phone number. A person with two numbers (or the
  same number saved in two formats) appeared twice with the same key, and Compose crashes on a repeated
  key. Suggestions are now one row per person with a unique key, digits typed with spaces or dashes match,
  and the dial pad's predictive list got the same protection.
- **Call notification timer started before the call was answered.** For outgoing calls the notification
  started its chronometer while the other phone was still ringing. It now says "Calling..." with no timer
  and only starts counting from the moment the call is connected (using Android's own connect time). A call
  on hold shows "On hold" and keeps its start time.

### New - look and feel
- **Defaults are plain White and plain Black** ("Auto" follows the phone). Every other theme is optional.
- **Liquid Glass** (dark) and **Frost Glass** (light): real glass panes with a bright specular edge over a
  slowly moving aurora light. The aurora uses no blur (cheap on mid-range phones), freezes when animation
  speed is Off or Battery Saver is on, and can be switched off.
- Two more optional themes: Obsidian Gold and Emerald Night.
- **Personalize** screen with live preview: theme, accent colour (presets + custom hue), glass frosting,
  shiny edge, aurora, corner roundness, avatar shape, list spacing, text size, animation speed
  (Off/Calm/Normal/Lively), list entrance animation, swipe actions, haptic strength, bottom bar style
  (floating/docked), tab names, dial pad key style (glass/flat/outline), reset.
- New motion toolkit: springy press feedback, staggered list entrance, pulsing halo, shimmer.
- Bottom bar: the glass bubble stretches while it travels between tabs, optional docked style, tab-name
  modes, a light haptic tick on change.
- **Onboarding redesigned**: five animated pages (welcome, dial pad that types itself, live recording
  waveform, shield scan, theme choice) with parallax, a stretching page indicator and a drifting glow.
- **More screen redesigned**: search, featured tiles, grouped sections with a one-line hint on every item.
- **About screen**: what's new, features and the open-source credits (also satisfies the fork notice the
  ShizuCallRecorder licence asks for).
- **Swipe actions** on recent calls: right = call, left = message.

### New - call recording (all optional; the existing recorder is unchanged)
- **Recordings hub** (the screen was rebuilt): status card (ready / recording / setup needed), storage and
  cloud counts, search by name / number / tag / note, quick filters (starred, new, bookmarked, in cloud,
  not backed up, incoming, outgoing), tag filters, source tabs, sort (newest, oldest, longest, largest,
  name), group by person, day headers, multi-select (star, back up, move to Private Space, delete).
- **Player with a real waveform**, scrub by touch, speed 0.75x-2x, +-10 s, and the same playback fixes the
  old player had.
- **Bookmarks**: a flag button on the call screen's recording bar marks a moment while recording; marks
  show as flags on the waveform and as chips you can tap to jump. You can also add them while listening.
- **Star, tags and a note** on every recording (stored beside the audio, never inside it).
- **Optional Google Drive backup, no login**: pick a folder in Android's own file picker (a folder in the
  Drive app). Wi-Fi only / charging only / automatic, retries with back-off, never uploads twice, shows
  per-recording cloud state. **Cloud-only mode**: nothing stays on the phone after a successful upload; until
  then the file waits in private app storage, never in the public Music folder. If an upload cannot finish the
  recording is kept and a notification says so.
- **Storage tools**: clean recordings older than 30 days, shorter than 5 seconds, or already in the cloud.
  Starred recordings are never touched.
- **Discard very short recordings** (optional: under 3 / 5 / 10 seconds).
- Quick quality presets next to the existing format and bitrate choices.

### Version
- versionName 1.8.0 -> 2.0.0, versionCode 15 -> 16.

### New dependencies
- `androidx.work:work-runtime-ktx:2.9.1` and `androidx.documentfile:documentfile:1.0.1` (module `appcalls`).

### Files added
- `app/src/main/java/com/ashudialer/app/ui/components/AshuMotion.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/AuroraBackground.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/PersonalizeScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingCloudSection.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingPlayerPanel.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingsHub.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingsHubParts.kt`
- `app/src/main/java/com/ashudialer/app/ui/theme/AshuStyle.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/cloud/CloudCopyWorker.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/cloud/CloudPrefs.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/cloud/CloudSync.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingMetaStore.kt`

### Files modified
- `app/build.gradle.kts`
- `app/src/main/java/com/ashudialer/app/MainActivity.kt`
- `app/src/main/java/com/ashudialer/app/data/AppSettingsRepository.kt`
- `app/src/main/java/com/ashudialer/app/telecom/CallNotificationHelper.kt`
- `app/src/main/java/com/ashudialer/app/telecom/InCallActivity.kt`
- `app/src/main/java/com/ashudialer/app/telecom/PixelInCallService.kt`
- `app/src/main/java/com/ashudialer/app/telecom/VideoCallActivity.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/AddCallDialog.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/Avatar.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/BottomNav.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/Haptics.kt`
- `app/src/main/java/com/ashudialer/app/ui/components/LiquidGlass.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/AboutScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/CallHistoryScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/CallScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/ContactDetailScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/DialerScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/MoreScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/OnboardingScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecentsScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingSettingsScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/RecordingsScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/screens/UnknownNumberDetailScreen.kt`
- `app/src/main/java/com/ashudialer/app/ui/theme/DialerColors.kt`
- `app/src/main/java/com/ashudialer/app/ui/theme/Theme.kt`
- `app/src/main/java/com/ashudialer/app/viewmodel/MainViewModel.kt`
- `appcalls/build.gradle.kts`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingForegroundService.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingLibrary.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingPrefs.kt`
- `appcalls/src/main/java/com/ashudialer/app/appcalls/recording/RecordingStorage.kt`
