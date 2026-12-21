#!/system/bin/sh
# Ashu Dialer - built-in mount layer.
#
# KernelSU (3.x) and APatch place a module's /system files only when a SEPARATE "metamodule" (meta-overlayfs, Mountify, ...) is
# installed. Without one, this module's system apps simply do not exist: the app never becomes a privileged system app and
# call recording keeps asking for Shizuku. Magisk mounts by itself.
#
# This script gives the Ashu module its OWN mount layer, so nothing else has to be installed. It uses the method of KernelSU's
# meta-overlayfs: one overlayfs per directory, the module's files as an extra lower layer above the real ones; and the same
# safety net: if the kernel refuses an overlay straight from /data, the module's files are copied into a small ext4 image and
# overlaid from there. Only the few directories this module ships are touched, and a directory whose files are already in place
# (Magisk or a metamodule did it) is left alone, so nothing is ever mounted twice.
#
# usage:  ashu_mount.sh [mount|status]
MODDIR="${0%/*}"
LOG=/data/local/tmp/ashu_mount.log
STATE=/data/local/tmp/ashu_mount.state
IMG="$MODDIR/ashu_system.img"
IMG_MNT="$MODDIR/.img"
DIRS="system/priv-app system/app system/etc/permissions system/etc/default-permissions system/etc/sysconfig"

say() { echo "$(date '+%H:%M:%S') $*" >> "$LOG"; }

# 0 when the module ships files in directory $1
has_files() {
  [ -n "$(find "$MODDIR/$1" -type f 2>/dev/null | head -n 1)" ]
}

# 0 when every file of the module's directory $1 can already be seen at its real place
in_place() {
  find "$MODDIR/$1" -type f 2>/dev/null | while IFS= read -r f; do
    [ -e "/${f#"$MODDIR"/}" ] || exit 1
  done
}

# overlay directory $1 with the files found under source root $2
overlay() {
  mount -t overlay ashu_overlay -o "lowerdir=$2/$1:/$1" "/$1" >> "$LOG" 2>&1
}

# mounts every directory that is not in place yet from source root $1; prints the ones that failed
mount_all() {
  failed=""
  for rel in $DIRS; do
    has_files "$rel" || continue
    if in_place "$rel"; then
      say "$rel: already in place"
      continue
    fi
    if overlay "$rel" "$1"; then
      say "$rel: overlay mounted"
    else
      failed="$failed $rel"
    fi
  done
  echo "$failed"
}

# the fallback: a small ext4 image that holds a copy of the module's files
prepare_image() {
  if [ ! -f "$IMG" ]; then
    truncate -s 192M "$IMG" >> "$LOG" 2>&1 || return 1
    /system/bin/mke2fs -t ext4 -O ^has_journal -F "$IMG" >> "$LOG" 2>&1 || { rm -f "$IMG"; return 1; }
  fi
  mkdir -p "$IMG_MNT"
  if ! mountpoint -q "$IMG_MNT" 2>/dev/null; then
    chcon u:object_r:ksu_file:s0 "$IMG" 2>/dev/null
    mount -t ext4 -o loop,rw,noatime "$IMG" "$IMG_MNT" >> "$LOG" 2>&1 || return 1
  fi
  rm -rf "$IMG_MNT/system"
  cp -af "$MODDIR/system" "$IMG_MNT/" >> "$LOG" 2>&1 || return 1
  chcon -R u:object_r:system_file:s0 "$IMG_MNT/system" 2>/dev/null
  return 0
}

do_mount() {
  : > "$LOG"
  say "Ashu mount layer, module dir $MODDIR (KSU=$KSU APATCH=$APATCH MAGISK=$MAGISK_VER_CODE)"

  if [ -f "$MODDIR/disable" ] || [ -f "$MODDIR/remove" ]; then
    echo "off" > "$STATE"
    return 0
  fi
  # Magisk places module files by itself.
  if [ -n "$MAGISK_VER_CODE" ] && [ "$KSU" != "true" ] && [ "$APATCH" != "true" ]; then
    say "Magisk mounts the module itself"
    echo "ok:magisk" > "$STATE"
    return 0
  fi
  if [ ! -d "$MODDIR/system" ]; then
    echo "fail:no system directory in the module" > "$STATE"
    return 0
  fi

  # Android only trusts app files that carry the system label.
  chcon -R u:object_r:system_file:s0 "$MODDIR/system" 2>/dev/null

  failed="$(mount_all "$MODDIR")"
  mode="direct"
  if [ -n "$failed" ]; then
    say "direct overlay failed for:$failed - trying the ext4 image"
    if prepare_image; then
      failed="$(mount_all "$IMG_MNT")"
      mode="image"
    else
      say "the ext4 image could not be prepared"
    fi
  fi

  # What does the phone see now?
  missing=""
  for rel in $DIRS; do
    has_files "$rel" || continue
    in_place "$rel" || missing="$missing $rel"
  done
  if [ -z "$missing" ]; then
    if grep -q "overlay mounted" "$LOG" 2>/dev/null; then
      echo "ok:$mode" > "$STATE"
    else
      echo "ok:external" > "$STATE"
    fi
  else
    echo "fail:$missing" > "$STATE"
  fi
  say "result: $(cat "$STATE")"
}

case "$1" in
  status)
    echo "state=$(cat "$STATE" 2>/dev/null)"
    tail -n 30 "$LOG" 2>/dev/null
    ;;
  *)
    do_mount
    ;;
esac
exit 0
