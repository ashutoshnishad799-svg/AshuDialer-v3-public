#!/system/bin/sh
# Applies everything that cannot be done by files alone: keeps the apps runnable, runtime permissions, app-ops, battery
# exemption and the default phone role. Runs at every boot (service.sh), from the Magisk Action button and from the Web UI.
MODDIR="${0%/*}"
PKG="com.ashudialer.app"
PKG_C="com.ashudialer.contacts"
APK_D="$MODDIR/system/priv-app/AshuDialer/AshuDialer.apk"
APK_C="$MODDIR/system/app/AshuContacts/AshuContacts.apk"

echo "[*] Ashu Dialer - System Mode"
echo "[i] Mount layer: $(cat /data/local/tmp/ashu_mount.state 2>/dev/null || echo 'not run yet')"

# The module's system copy only exists through a mount. A root manager that "hides" itself from an app (KernelSU / APatch
# "Umount modules", Magisk DenyList) removes that mount for the app, and then the app cannot even open its own APK: it
# crashes at start and shows a plain Android icon. The cure: ALSO install the very same APK as an ordinary update of the
# system app. The update lives in /data (always visible), keeps the system app's privileges, and keeps the app's data.
ensure_data_copy() {
  pkg="$1"; apk="$2"
  [ -f "$apk" ] || return 0
  cur="$(pm path "$pkg" 2>/dev/null | head -n 1)"
  [ -z "$cur" ] && return 0
  case "$cur" in
    package:/data/*)
      echo "[+] $pkg runs from /data (works even when modules are hidden from apps)"
      return 0
      ;;
  esac
  echo "[*] Installing $pkg as an update so every app can open it..."
  size="$(wc -c < "$apk")"
  if pm install -r -d -S "$size" < "$apk" >/data/local/tmp/ashu_install.log 2>&1; then
    echo "[+] $pkg installed from /data"
  else
    cp "$apk" /data/local/tmp/ashu_update.apk 2>/dev/null && chmod 644 /data/local/tmp/ashu_update.apk
    if pm install -r -d /data/local/tmp/ashu_update.apk >>/data/local/tmp/ashu_install.log 2>&1; then
      echo "[+] $pkg installed from /data"
    else
      echo "[!] Could not install $pkg as an update: $(tail -n 1 /data/local/tmp/ashu_install.log)"
      echo "    Turn OFF 'Umount modules' for Ashu Dialer in KernelSU / APatch (or remove it from the Magisk DenyList)."
    fi
    rm -f /data/local/tmp/ashu_update.apk
  fi
}

DP="$(pm path "$PKG" 2>/dev/null | head -n 1)"
if [ -z "$DP" ]; then
  echo "[!] Ashu Dialer is not installed yet. Reboot once after flashing the module."
  exit 0
fi

ensure_data_copy "$PKG" "$APK_D"
ensure_data_copy "$PKG_C" "$APK_C"
DP="$(pm path "$PKG" 2>/dev/null | head -n 1)"
CP="$(pm path "$PKG_C" 2>/dev/null | head -n 1)"

pm enable "$PKG" >/dev/null 2>&1 || true
cmd package install-existing --user 0 "$PKG" >/dev/null 2>&1 || true

# Runtime permissions (the system "default permission" file only applies on a fresh system, so grant them here).
for perm in READ_PHONE_STATE READ_PHONE_NUMBERS CALL_PHONE ANSWER_PHONE_CALLS READ_CALL_LOG WRITE_CALL_LOG \
            READ_CONTACTS WRITE_CONTACTS RECORD_AUDIO READ_SMS SEND_SMS POST_NOTIFICATIONS; do
  pm grant "$PKG" "android.permission.$perm" >/dev/null 2>&1 || true
done

for op in RECORD_AUDIO SYSTEM_ALERT_WINDOW POST_NOTIFICATION WRITE_SETTINGS RUN_ANY_IN_BACKGROUND; do
  appops set "$PKG" "$op" allow >/dev/null 2>&1 || true
done
cmd deviceidle whitelist +"$PKG" >/dev/null 2>&1 || true
cmd notification allow_dnd "$PKG" >/dev/null 2>&1 || true

# Default phone app + call screening (set "ashu_module_set_default" to 0 in the Web UI to leave the roles alone).
SETDEF="$(settings get global ashu_module_set_default 2>/dev/null)"
if [ "$SETDEF" != "0" ]; then
  cmd role add-role-holder --user 0 android.app.role.DIALER "$PKG" 0 >/dev/null 2>&1 || \
    cmd role add-role-holder android.app.role.DIALER "$PKG" 0 >/dev/null 2>&1 || true
  cmd role add-role-holder --user 0 android.app.role.CALL_SCREENING "$PKG" 0 >/dev/null 2>&1 || \
    cmd role add-role-holder android.app.role.CALL_SCREENING "$PKG" 0 >/dev/null 2>&1 || true
  echo "[+] Default phone app and call screening set to Ashu Dialer"
fi

if [ -n "$CP" ]; then
  for perm in READ_CONTACTS WRITE_CONTACTS READ_CALL_LOG CALL_PHONE POST_NOTIFICATIONS; do
    pm grant "$PKG_C" "android.permission.$perm" >/dev/null 2>&1 || true
  done
  echo "[+] Ashu Contacts permissions granted"
fi

# Is the privileged audio permission really granted?
if dumpsys package "$PKG" 2>/dev/null | grep -q "android.permission.CAPTURE_AUDIO_OUTPUT: granted=true"; then
  echo "[+] CAPTURE_AUDIO_OUTPUT granted: call recording works without Shizuku"
else
  echo "[!] CAPTURE_AUDIO_OUTPUT is NOT granted. Is the app in /system/priv-app? (pm path: $DP)"
fi
echo "[i] Dialer: ${DP:-NOT INSTALLED}"
echo "[i] Contacts: ${CP:-not installed}"
echo "[+] Completed"
