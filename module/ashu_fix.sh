#!/system/bin/sh
# Applies everything that cannot be done by files alone: runtime permissions, app-ops, battery exemption and the default
# phone role. Runs at every boot (service.sh), from the Magisk Action button and from the Web UI.
MODDIR="${0%/*}"
PKG="com.ashudialer.app"
PKG_C="com.ashudialer.contacts"

echo "[*] Ashu Dialer - System Mode"

DP="$(pm path "$PKG" 2>/dev/null | head -n 1)"
CP="$(pm path "$PKG_C" 2>/dev/null | head -n 1)"

if [ -z "$DP" ]; then
  echo "[!] Ashu Dialer is not installed yet. Reboot once after flashing the module."
  exit 0
fi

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
