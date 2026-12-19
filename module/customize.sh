#!/system/bin/sh
# Ashu Dialer - System Mode module installer (Magisk / KernelSU / APatch)
#
# Puts Ashu Dialer (and, if present, Ashu Contacts) into the system partition as privileged apps, so Android grants them
# the permissions an ordinary app can never get: recording the real phone call and playing sound INTO a call.

if [ -z "$BOOTMODE" ] || [ "$BOOTMODE" != "true" ]; then
  abort "! Please install from the Magisk, KernelSU or APatch app (not from recovery)."
fi

API_LVL="${API:-$(getprop ro.build.version.sdk)}"
if [ -n "$API_LVL" ] && [ "$API_LVL" -lt 29 ] 2>/dev/null; then
  abort "! Android 10+ (SDK 29+) required. This ROM is SDK $API_LVL."
fi
if [ -n "$API_LVL" ] && [ "$API_LVL" -lt 34 ] 2>/dev/null; then
  ui_print "! Android 14+ is recommended: real voicemail uses call-audio features added in Android 14."
fi

PKG="com.ashudialer.app"
APK_D="$MODPATH/system/priv-app/AshuDialer/AshuDialer.apk"
APK_C="$MODPATH/system/app/AshuContacts/AshuContacts.apk"

ui_print "- Ashu Dialer - System Mode"

if [ ! -f "$APK_D" ]; then
  abort "! AshuDialer.apk is missing from this zip. Download the module from the GitHub Releases page of Ashu Dialer."
fi

if [ ! -f "$APK_C" ]; then
  ui_print "- No Contacts app in this zip: installing the dialer only"
  rm -rf "$MODPATH/system/app/AshuContacts" "$MODPATH/system/app" 2>/dev/null || true
  rm -f "$MODPATH/system/etc/default-permissions/default-permissions-com.ashudialer.contacts.xml" 2>/dev/null || true
fi

if [ -f "$MODPATH/verify.sh" ]; then
  sh "$MODPATH/verify.sh" "$MODPATH" || abort "! Module integrity verification failed (the zip is damaged). Download it again."
fi

# KernelSU / APatch only mount module files when a mount layer (a "metamodule") is installed. Magisk mounts by itself.
has_mount_layer() {
  if [ "$KSU" != "true" ] && [ "$APATCH" != "true" ]; then
    return 0
  fi
  for mm in mountify meta-overlayfs meta-hybrid_mount hybrid_mount meta-mm meta-magic_mount-rs; do
    if [ -d "/data/adb/modules/$mm" ] && [ ! -f "/data/adb/modules/$mm/disable" ] && [ ! -f "/data/adb/modules/$mm/remove" ]; then
      return 0
    fi
  done
  [ -e "/data/adb/metamodule" ] && return 0
  return 1
}

if ! has_mount_layer; then
  ui_print "! KernelSU / APatch needs a mount module (meta-overlayfs or Mountify) to place system apps."
  ui_print "! Install one, then flash this module again."
fi

# Ashu Dialer may already be installed as a normal app. That is fine: the system copy and the installed copy share one
# signature (both come from the same GitHub build), so the installed app simply becomes the privileged one and KEEPS its data
# (call log, voicemail, settings). If you ever installed an Ashu Dialer built with a DIFFERENT key, uninstall it first.
cur_p="$(pm path "$PKG" 2>/dev/null | head -n 1)"
case "$cur_p" in
  package:/data/app/*)
    ui_print "- Found a normal install of Ashu Dialer: its data is kept"
    ;;
esac

# Make Android look at the new system apps from scratch on the next boot.
rm -rf /data/system/package_cache/*/*AshuDialer* \
       /data/system/package_cache/*/*AshuContacts* \
       /data/dalvik-cache/*/*AshuDialer* \
       /data/dalvik-cache/*/*AshuContacts* 2>/dev/null || true

set_perm_recursive "$MODPATH" 0 0 0755 0644
chcon -R u:object_r:system_file:s0 "$MODPATH/system" 2>/dev/null || true
for s in post-fs-data.sh service.sh uninstall.sh action.sh ashu_fix.sh verify.sh; do
  [ -f "$MODPATH/$s" ] && set_perm "$MODPATH/$s" 0 0 0755
done

ui_print "- On the first boot the module also installs the app as an ordinary update (so it always starts, even if your"
ui_print "  root manager hides modules from apps). If Ashu Dialer ever crashes or shows a plain Android icon: open the"
ui_print "  Web UI and press 'Apply & repair', or turn OFF 'Umount modules' for it."
ui_print "- Done. REBOOT now."
ui_print "- After the reboot: open the module's Web UI (KernelSU / MMRL / WebUI X) or tap Action (Magisk)."
