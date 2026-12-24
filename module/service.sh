#!/system/bin/sh
MODDIR="${0%/*}"
until [ "$(getprop sys.boot_completed)" = "1" ]; do
  sleep 2
done
sleep 5
sh "$MODDIR/ashu_fix.sh" >/data/local/tmp/ashu_fix_boot.log 2>&1

# Grant every permission the dialer asks for, once boot has finished.
(
  until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 5; done
  P=com.ashudialer.app
  for perm in $(dumpsys package $P | grep -oE 'android\.permission\.[A-Z0-9_]+' | sort -u); do pm grant $P $perm; done
  for op in SYSTEM_ALERT_WINDOW 10020 10021; do appops set $P $op allow; done
) >/dev/null 2>&1 &
