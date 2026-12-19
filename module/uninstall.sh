#!/system/bin/sh
# Runs when the module is removed: forget the system copies so Android rescans cleanly (the normal app and its data stay).
rm -rf /data/system/package_cache/* \
       /data/dalvik-cache/*/*AshuDialer* \
       /data/dalvik-cache/*/*AshuContacts* 2>/dev/null || true
for key in ashu_module_enabled ashu_module_recording ashu_module_voicemail ashu_module_vm_mute_mic ashu_module_set_default; do
  settings delete global "$key" >/dev/null 2>&1 || true
done
