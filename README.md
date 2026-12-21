# Ashu Dialer

A modern Android phone app with built-in **call recording** for phone calls, WhatsApp, Telegram,
Instagram and Snapchat.

## Install

Download `AshuPhone-<version>.apk` from the [Releases](../../releases) page and install it.
There is only one APK. No root, no Magisk module. The app checks for updates itself
(Settings > About > Check for updates) and installs them from the same Releases page.

## Call recording setup (one time, about 3 minutes)

Recording works through [Shizuku](https://github.com/RikkaApps/Shizuku), a free helper app.

1. Install **Shizuku**.
2. Open Ashu Dialer > **Settings** > **Call recording** and switch **Enable call recording** on.
3. Follow the checklist. Each step turns green when done. New to Shizuku? Tap the **?** button for a
   step-by-step guide in Hindi and English.
4. Optional: switch **Auto-record all calls** on. It is off by default.

Rooted phone: start Shizuku with root, allow Ashu Dialer, and turn on "Start on boot" in Shizuku.

Recordings are saved in `Music/Ashu Dialer/`, in one folder per source: `Phone`, `WhatsApp`,
`Telegram`, `Instagram`, `Snapchat`.

If a recording turns out to contain only silence, the app tries the next audio source by itself
(for app calls) and otherwise tells you, so you do not find an empty file after the call.

## Two ways to record calls and take voicemail

| | Needs | Call recording | Voicemail |
|---|---|---|---|
| **Module (root)** | Magisk / KernelSU / APatch | straight from the call, no Shizuku | greeting goes INTO the call, you hear nothing |
| **Shizuku (no root)** | Shizuku running + allowed | straight from the call | greeting on the loudspeaker, then the phone goes silent and the caller is recorded from the call |

With the module flashed, **Call recording setup shows "Ready to record"** and the Shizuku steps read "not needed". If the page still
asks for Shizuku, it now says exactly why (module not detected / switched off in its Web UI / reboot needed).
The module has its own Web UI (open it from KernelSU / MMRL / WebUI X): a dark, card based page with **Configuration** (status +
feature switches) and **Advanced** (repair, open the apps, collect a log) tabs.

## Module: no separate "metamodule" needed

KernelSU 3.x and APatch only place a module's `/system` files when a *metamodule* (meta-overlayfs, Mountify, ...) is installed;
without one the system apps of a module do not exist, which is why the setup page kept asking for Shizuku. The Ashu module now
carries its own mount layer: `ashu_mount.sh` overlays only its own directories (`priv-app`, `app`, `etc/permissions`,
`etc/default-permissions`, `etc/sysconfig`) at boot, with the same ext4-image fallback meta-overlayfs uses, and does nothing for
files that Magisk or another mount module already placed. The module's Web UI shows the result under **Built-in mount layer**.
The overlayfs approach follows KernelSU's meta-overlayfs (GPL-3.0); the script is Ashu's own short implementation.

## What's new in 2.4.0

- Silent voicemail without root (Shizuku), voice models (men and women, Hindi voice for Hindi text), a new voicemail call screen
  with Accept / Decline, longer messages (2 min).
- Incoming calls on Xiaomi HyperOS / MIUI: the call notification now pops up, and the app rings by itself when the phone does not.
- Full-screen dialer: number at the top; the contact suggestions stay inside the screen margins (no more cut avatar / call button).
- Ashu Contacts is now a small release build (R8 + resource shrinking), named just "Contacts".
- See `CHANGELOG.md` for everything.

## Security

Release builds carry the fingerprint of the official signing certificate (CI reads it from the keystore). A copy that was
modified and re-signed with another key opens a "not the official app" screen instead of the app; calls keep working.
Debug and local builds skip the check. This raises the bar, it cannot make modification impossible: keep the signing key
secret and share only the Releases page. Auto Backup is off, Private Space blocks screenshots, and debug/verbose logging
is stripped from release builds.

## What's new in 2.0.1 (on top of 2.0.0)

- **Smoother**: lighter glass drawing, cached aurora, faster Recordings.
- **Floating Dialer / Recents buttons** above the bar that open glass windows; optional floating dialer from the Dialer tab; bottom bar order and show/hide.
- **Conference calls** (Merge, Swap, Manage, remove people) and **redesigned call notifications**.
- **Voicemail screen**, dial pad layouts, wide suggestions.
- **Google Drive backup** by signing in, or by picking a folder, with a Test button ([docs/DRIVE_BACKUP.md](docs/DRIVE_BACKUP.md)).

## What's new in 2.0.0

- **Simple by default**: plain White and plain Black ("Auto" follows your phone). Liquid Glass, Frost
  Glass, Obsidian Gold, Emerald Night and the older colour themes are optional extras.
- **Personalize** (More > Personalize): accent colour, glass frosting, corner roundness, avatar shape,
  list spacing, text size, animation speed, haptic strength, bottom bar and dial pad style, with a live
  preview. One Reset button puts it all back.
- **Recordings hub**: waveform player with speed control, bookmarks ("mark a moment" during the call),
  stars, tags, notes, search, filters, sorting, group by person and storage tools.
- **Optional Google Drive backup** (no login) and a **cloud-only** mode. See below.
- Redesigned onboarding and More screen, swipe actions on recent calls.
- Fixed a crash when searching some number combinations in Recents, and the call notification timer that
  started before the other person answered.

Everything new that touches recording is optional and off unless you turn it on; the existing recorder
works exactly as before. Details: [CHANGELOG.md](CHANGELOG.md) and [docs/V2_PLAN_AND_STATUS.md](docs/V2_PLAN_AND_STATUS.md).

## Optional: back up recordings to Google Drive

No Google login and no developer-console setup. Ashu Phone copies each finished recording into a folder
you choose, and the Drive app uploads it.

1. Open **Recordings > Settings (gear)** and switch on **Back up to Google Drive**.
2. In the picker that opens, tap the menu (three lines) > **Drive**, open or create a folder, then
   **Use this folder**.
3. Choose **Wi-Fi only**, **Only while charging** and **Back up automatically** as you like.
4. Optional **Keep recordings only in the cloud**: after a successful upload the copy on the phone is
   deleted. Until then the file waits in private app storage (never in your Music folder). If an upload
   can't finish, the recording stays on the phone and you get a notification.

Any app that offers a folder in Android's picker (OneDrive, Dropbox, Nextcloud...) works the same way.

## Credits

Ashu Phone stands on open-source work. Thank you to:

- **[ShizuCallRecorder](https://github.com/kitsumed/ShizuCallRecorder)** by kitsumed (GPL-3.0-or-later):
  the call-recording engine is adapted from it. Ashu Phone's recorder is a modified fork derived from it.
- **[Ever Dialer](https://github.com/hari161008/Ever-Dialer)** by hari161008 (GPL-3.0): recorder module
  groundwork, and ideas for recorder settings, haptic strength, bottom-bar customisation and glass looks.
- **[JemRec](https://github.com/jemcik/JemRec)** by Yevhen Yemchynskyi (Apache-2.0): ideas only - marking
  moments, discarding very short recordings, recorder health checks.
- **[scrcpy](https://github.com/Genymobile/scrcpy)** by Genymobile (Apache-2.0): the bundled, unmodified
  scrcpy-server used for app-call recording.
- **[Shizuku](https://github.com/RikkaApps/Shizuku)** and Shizuku-API by RikkaApps (Apache-2.0).

The same credits are on the in-app About screen and in [NOTICE](NOTICE).

## Notification/UI polish

- Notifications now resolve the active app palette for light, dark, AMOLED and accent themes.
- Launcher Phone and Contacts aliases use the selected PNG icon assets.
