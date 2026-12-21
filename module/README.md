# Ashu Dialer - System Mode module

A Magisk / KernelSU / APatch module. It puts **Ashu Dialer** (and the separate **Ashu Contacts** app) into the system
partition as privileged apps. Android then gives them permissions a normal app can never have:

* **Call recording without Shizuku** - the real call is recorded straight from the call stream.
* **Real voicemail** - the greeting is played INTO the call (the caller hears it) and the caller's voice is recorded from the
  call stream. You hear nothing: no loudspeaker.
* All the runtime permissions, default phone app + call screening, battery exemption are applied for you.
* A **Web UI** (KernelSU / MMRL / WebUI X): status, switches, diagnostics.

## Get it
GitHub Actions builds it with every app build: open the repository's **Releases** (file `AshuDialer-Module.zip`) or the
**Actions > AshuDialer-Module** artifact. It contains the APKs of the same build, so they share one signing key.

## Install
1. Install / update Ashu Dialer normally first (same GitHub build).
2. Flash `AshuDialer-Module.zip` in Magisk, KernelSU or APatch. Nothing else is needed: the module has its own **built-in mount
   layer** (`ashu_mount.sh`, the overlayfs method of KernelSU's meta-overlayfs), so no meta-overlayfs / Mountify.
3. Reboot. Open the module's Web UI (or press Action in Magisk) and check that everything is green.
4. In Ashu Dialer: Voicemail > Setup shows "Module mode: real voicemail".

## If the app crashes or shows a plain Android icon
That means the app could not open its APK: root managers (KernelSU / APatch "Umount modules", Magisk DenyList) remove module
mounts for apps they hide from. The module fixes this by itself at boot - it installs the same APK as an ordinary update of the
system app (it runs from /data, keeps the system privileges and keeps your data). Press **Apply & repair** in the Web UI to do
it right now.

## Call recording
In module mode call recording is switched on the first time the app starts (and set to record every call, once). After that
the app's own settings win. Recordings land in the normal Recordings screen.

## Safety
* The module sets `ro.control_privapp_permissions=log`, so a permission missing from the allowlist can never stop the phone
  from booting.
* To remove it: disable/remove the module in the manager and reboot. The normal app and its data stay.
* `module/build_module.sh` warns if the APK asks for a privileged permission that is not in
  `system/etc/permissions/privapp-permissions-com.ashudialer.app.xml`.

## What differs from the AxionOS module
That module replaces the ROM's own dialer and contacts. This one adds Ashu Dialer and Ashu Contacts next to whatever the
ROM has, keeps the app's data, and does not touch other apps.
