#!/system/bin/sh
MODDIR="${0%/*}"

# Disabled or being removed: touch nothing.
if [ -f "$MODDIR/disable" ] || [ -f "$MODDIR/remove" ]; then
  exit 0
fi

# Built-in mount layer: puts the module's system files in place itself (KernelSU / APatch need no extra "metamodule").
[ -f "$MODDIR/ashu_mount.sh" ] && sh "$MODDIR/ashu_mount.sh" mount

# Safety net: if the ROM enforces its privileged-permission allowlist, one permission missing from it would stop the phone
# from booting. "log" only writes a line to the log (the permission is just not granted). Same trick the AxionOS module uses.
if command -v resetprop >/dev/null 2>&1; then
  resetprop -n ro.control_privapp_permissions log 2>/dev/null || true
fi

for f in "$MODDIR/service.sh" "$MODDIR/uninstall.sh" "$MODDIR/ashu_fix.sh" "$MODDIR/ashu_mount.sh" "$MODDIR/action.sh"; do
  [ -f "$f" ] && chmod 0755 "$f" 2>/dev/null
done
[ -d "$MODDIR/system" ] && chcon -R u:object_r:system_file:s0 "$MODDIR/system" 2>/dev/null

# One-time: clear stale package caches so the system apps are scanned fresh.
STAMP="$MODDIR/.cache_cleaned_v1"
if [ ! -f "$STAMP" ]; then
  rm -rf /data/system/package_cache/*/*AshuDialer* \
         /data/system/package_cache/*/*AshuContacts* \
         /data/dalvik-cache/*/*AshuDialer* \
         /data/dalvik-cache/*/*AshuContacts* 2>/dev/null || true
  touch "$STAMP"
fi
