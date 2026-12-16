#!/usr/bin/env bash
# Builds the flashable module zip.
#
#   module/build_module.sh <AshuDialer.apk> [AshuContacts.apk] [version] [out.zip]
#
# The APKs MUST come from the same GitHub build (same signing key) as the Ashu Dialer you have installed.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APK_D="${1:?usage: build_module.sh <AshuDialer.apk> [AshuContacts.apk] [version] [out.zip]}"
APK_C="${2:-}"
VERSION="${3:-v1.0}"
OUT="${4:-$HERE/../build/AshuDialer-Module-$VERSION.zip}"

STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT

echo "[*] staging module in $STAGE"
rsync -a --exclude 'build_module.sh' --exclude 'README.md' --exclude '*.zip' "$HERE/" "$STAGE/" 2>/dev/null || {
  cp -a "$HERE/." "$STAGE/"
  rm -f "$STAGE/build_module.sh" "$STAGE/README.md"
}

mkdir -p "$STAGE/system/priv-app/AshuDialer"
cp "$APK_D" "$STAGE/system/priv-app/AshuDialer/AshuDialer.apk"
if [ -n "$APK_C" ] && [ -f "$APK_C" ]; then
  mkdir -p "$STAGE/system/app/AshuContacts"
  cp "$APK_C" "$STAGE/system/app/AshuContacts/AshuContacts.apk"
  echo "[+] Ashu Contacts included"
else
  echo "[i] no Contacts APK given: building a dialer-only module"
fi

# version in module.prop (versionCode = digits of the version, or the CI run number)
CODE="$(echo "$VERSION" | tr -cd '0-9')"
CODE="${CODE:-1}"
sed -i "s/^version=.*/version=$VERSION/; s/^versionCode=.*/versionCode=$CODE/" "$STAGE/module.prop"

# Heads-up check: every signature|privileged permission the app asks for must be in the allowlist.
python3 - "$APK_D" "$STAGE/system/etc/permissions/privapp-permissions-com.ashudialer.app.xml" <<'PY'
import re, subprocess, sys, shutil, glob, os
apk, xml = sys.argv[1], sys.argv[2]
allowed = set(re.findall(r'<permission name="([^"]+)"', open(xml, encoding="utf-8").read()))
aapt = shutil.which("aapt2")
if not aapt:
    for root in (os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"), "/usr/local/lib/android/sdk"):
        if root:
            hits = sorted(glob.glob(os.path.join(root, "build-tools", "*", "aapt2")))
            if hits:
                aapt = hits[-1]
                break
if not aapt:
    print("[i] aapt2 not found: skipping the privileged-permission check")
    sys.exit(0)
out = subprocess.run([aapt, "dump", "permissions", apk], capture_output=True, text=True).stdout
asked = set(re.findall(r"uses-permission(?:-sdk-23)?: name='([^']+)'", out))
suspicious = re.compile(r"^android\.permission\.(CAPTURE_|MODIFY_|READ_PRIVILEGED_|INTERACT_ACROSS_|WRITE_SECURE_|STATUS_BAR|INSTALL_PACKAGES|DELETE_PACKAGES|MANAGE_USERS|CALL_PRIVILEGED|CALL_AUDIO_INTERCEPTION|BYPASS_CONCURRENT|READ_PRECISE_PHONE_STATE)")
missing = sorted(p for p in asked if suspicious.match(p) and p not in allowed)
unused = sorted(p for p in allowed if p not in asked)
if missing:
    print("[!] WARNING: the app asks for privileged-looking permissions that are NOT in the allowlist:")
    for p in missing:
        print("      " + p)
    print("    (the module sets ro.control_privapp_permissions=log, so the phone still boots; add them to the XML to grant them)")
else:
    print("[+] privileged permission check passed (" + str(len(allowed)) + " allowlisted)")
if unused:
    print("[i] allowlisted but not requested by this APK: " + ", ".join(unused))
PY

# integrity list + verifier (customize.sh runs it)
cat > "$STAGE/verify.sh" <<'VERIFY'
#!/system/bin/sh
TARGET_DIR="${1:-${0%/*}}"
HASHFILE="$TARGET_DIR/hash"
[ -f "$HASHFILE" ] || exit 1
while IFS='|' read -r RELPATH EXPECT_SHA256; do
  [ -z "$RELPATH" ] && continue
  FILE="$TARGET_DIR/$RELPATH"
  [ -f "$FILE" ] || { echo "! Missing: $RELPATH"; exit 1; }
  ACTUAL_SHA256=$(sha256sum "$FILE" | awk '{print $1}')
  [ "$ACTUAL_SHA256" = "$EXPECT_SHA256" ] || { echo "! Hash mismatch: $RELPATH"; exit 1; }
done < "$HASHFILE"
exit 0
VERIFY
chmod +x "$STAGE"/*.sh
( cd "$STAGE" && for f in system/priv-app/AshuDialer/AshuDialer.apk system/app/AshuContacts/AshuContacts.apk \
    system/etc/permissions/privapp-permissions-com.ashudialer.app.xml; do
    [ -f "$f" ] && echo "$f|$(sha256sum "$f" | awk '{print $1}')"
  done ) > "$STAGE/hash"

mkdir -p "$(dirname "$OUT")"
rm -f "$OUT"
python3 - "$STAGE" "$OUT" <<'PY'
import os, sys, zipfile
stage, out = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    first = "META-INF/com/google/android/update-binary"
    z.write(os.path.join(stage, first), first)
    for dp, dn, fn in os.walk(stage):
        dn.sort()
        for f in sorted(fn):
            full = os.path.join(dp, f)
            rel = os.path.relpath(full, stage).replace(os.sep, "/")
            if rel == first:
                continue
            info = zipfile.ZipInfo.from_file(full, rel)
            info.compress_type = zipfile.ZIP_DEFLATED
            with open(full, "rb") as fh:
                z.writestr(info, fh.read())
print("[+] wrote", out)
PY
