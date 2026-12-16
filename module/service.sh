#!/system/bin/sh
MODDIR="${0%/*}"
until [ "$(getprop sys.boot_completed)" = "1" ]; do
  sleep 2
done
sleep 5
sh "$MODDIR/ashu_fix.sh" >/data/local/tmp/ashu_fix_boot.log 2>&1
