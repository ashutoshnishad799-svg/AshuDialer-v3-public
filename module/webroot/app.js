/* Ashu Dialer - System Mode: Web UI.
 * Runs inside KernelSU / MMRL / WebUI X, which give the page a global `ksu.exec(command, optionsJson, callbackName)`.
 * Outside those apps (a normal browser) the page switches to a preview with sample data.
 */
(function () {
  'use strict';

  var PKG = 'com.ashudialer.app';
  var PKG_C = 'com.ashudialer.contacts';
  var MODDIR = '/data/adb/modules/ashu_dialer_module';

  var SWITCHES = [
    { key: 'ashu_module_enabled', title: 'System mode', sub: 'Master switch. Off = the app behaves like a normal install.', def: 1 },
    { key: 'ashu_module_recording', title: 'Call recording without Shizuku', sub: 'Records the real call straight from the call stream.', def: 1 },
    { key: 'ashu_module_voicemail', title: 'Real voicemail', sub: 'The caller hears your greeting in the call and you hear nothing.', def: 1 },
    { key: 'ashu_module_vm_mute_mic', title: 'Mute my microphone while the greeting plays', sub: 'Try this if the caller hears room noise under the greeting.', def: 0 },
    { key: 'ashu_module_set_default', title: 'Keep Ashu Dialer as the default phone app', sub: 'Applied again at every boot.', def: 1 }
  ];

  // ---- talking to the phone ----------------------------------------------------------------------------------------

  var inKsu = (typeof ksu !== 'undefined') && ksu && typeof ksu.exec === 'function';
  var seq = 0;

  function sh(cmd) {
    return new Promise(function (resolve) {
      if (!inKsu) {
        resolve(demo(cmd));
        return;
      }
      var cb = '__ashu_cb_' + Date.now() + '_' + (seq++);
      window[cb] = function (errno, stdout, stderr) {
        delete window[cb];
        resolve({ errno: errno, out: String(stdout || ''), err: String(stderr || '') });
      };
      try {
        ksu.exec(cmd, '{}', cb);
      } catch (e) {
        delete window[cb];
        resolve({ errno: -1, out: '', err: String(e) });
      }
    });
  }

  var STATUS_SCRIPT = String.raw`
echo "dialer_path=$(pm path com.ashudialer.app 2>/dev/null | head -n 1)"
echo "contacts_path=$(pm path com.ashudialer.contacts 2>/dev/null | head -n 1)"
dumpsys package com.ashudialer.app 2>/dev/null | grep -E "android\.permission\.(CAPTURE_AUDIO_OUTPUT|MODIFY_AUDIO_ROUTING|CALL_AUDIO_INTERCEPTION|CAPTURE_VOICE_COMMUNICATION_OUTPUT|RECORD_AUDIO): granted=" | sed -E 's/^ *android\.permission\.([A-Z_]+): granted=(true|false).*/perm_\1=\2/'
echo "flags=$(dumpsys package com.ashudialer.app 2>/dev/null | grep -E 'pkgFlags=|privateFlags=' | tr '\n' ' ')"
echo "role_dialer=$(cmd role get-role-holders --user 0 android.app.role.DIALER 2>/dev/null | tr -d '\n')"
echo "privapp_mode=$(getprop ro.control_privapp_permissions)"
echo "tx_count=$(dumpsys media.audio_policy 2>/dev/null | grep -i -c -E 'Telephony Tx|TELEPHONY_TX')"
echo "android=$(getprop ro.build.version.release)"
echo "sdk=$(getprop ro.build.version.sdk)"
echo "device=$(getprop ro.product.model)"
echo "modver=$(grep '^version=' /data/adb/modules/ashu_dialer_module/module.prop 2>/dev/null | cut -d= -f2)"
echo "mount_state=$(cat /data/local/tmp/ashu_mount.state 2>/dev/null)"
`;

  function statusScript() {
    var lines = [STATUS_SCRIPT];
    SWITCHES.forEach(function (s) {
      lines.push('echo "sw_' + s.key + '=$(settings get global ' + s.key + ' 2>/dev/null)"');
    });
    return lines.join('\n');
  }

  // ---- pure helpers (also used by the tests) -----------------------------------------------------------------------

  function parseKV(text) {
    var out = {};
    String(text || '').split('\n').forEach(function (line) {
      var i = line.indexOf('=');
      if (i <= 0) return;
      out[line.slice(0, i).trim()] = line.slice(i + 1).trim();
    });
    return out;
  }

  function switchValue(kv, sw) {
    var raw = kv['sw_' + sw.key];
    if (raw === undefined || raw === '' || raw === 'null') return sw.def === 1;
    return raw !== '0';
  }

  function evaluate(kv) {
    var dialerPath = kv.dialer_path || '';
    var installed = dialerPath.indexOf('package:') === 0;
    var flags = kv.flags || '';
    var cap = kv.perm_CAPTURE_AUDIO_OUTPUT === 'true';
    var routing = kv.perm_MODIFY_AUDIO_ROUTING === 'true' || kv.perm_CALL_AUDIO_INTERCEPTION === 'true';
    var mic = kv.perm_RECORD_AUDIO === 'true';
    var systemApp = /\bSYSTEM\b/.test(flags) || /PRIVILEGED/.test(flags) || /^package:\/(system|product|system_ext)\//.test(dialerPath);
    // The app must run from /data (an update of the system app). From the module's mount only, an app that is hidden from
    // root managers cannot open its APK: it crashes at start and shows a plain Android icon.
    var fromData = /^package:\/data\//.test(dialerPath);
    var tx = parseInt(kv.tx_count || '0', 10) > 0;
    var isDefault = (kv.role_dialer || '').indexOf(PKG) >= 0;
    var contacts = (kv.contacts_path || '').indexOf('package:') === 0;
    var enforce = kv.privapp_mode || '';
    var mountState = kv.mount_state || '';
    var mountOk = mountState.indexOf('ok') === 0;
    var mountLabel = {
      'ok:direct': 'overlayfs (built in)',
      'ok:image': 'overlayfs from an ext4 image (built in)',
      'ok:external': 'files placed by Magisk or another mount module',
      'ok:magisk': 'Magisk mounts by itself',
      'off': 'module is disabled'
    }[mountState] || (mountState ? mountState.replace(/^fail:/, 'could not place:') : 'not run yet - reboot');

    var level, title, text;
    if (!installed) {
      level = 'bad';
      title = 'Ashu Dialer not found';
      text = 'Install the Ashu Dialer app, or reboot once after flashing this module.';
    } else if (cap && !fromData) {
      level = 'warn';
      title = 'Needs a repair';
      text = 'Ashu Dialer must also be installed as an update so it can start. Press "Apply & repair" below.';
    } else if (cap && mic) {
      level = 'ok';
      title = 'System mode is active';
      text = routing && tx
        ? 'Call recording and real voicemail are ready.'
        : 'Call recording is ready. Voicemail audio into the call is not available on this phone (see the list).';
    } else if (cap) {
      level = 'warn';
      title = 'Almost there';
      text = 'Allow the microphone for Ashu Dialer (press Apply roles & permissions).';
    } else {
      level = 'warn';
      title = 'Installed, but not privileged yet';
      text = mountState.indexOf('fail') === 0
        ? 'The built-in mount layer could not place the system apps on this phone. Press Collect log and send it.'
        : 'Reboot once after flashing: the module places its own system apps (no extra mount module is needed).';
    }

    var checks = [
      { ok: installed ? 'ok' : 'bad', title: 'Ashu Dialer installed', detail: dialerPath.replace('package:', '') || 'not found' },
      { ok: systemApp ? 'ok' : 'bad', title: 'Running as a privileged system app', detail: systemApp ? 'yes' : 'no - reboot once after flashing' },
      { ok: mountOk ? 'ok' : (mountState ? 'bad' : 'warn'), title: 'Built-in mount layer (no extra module needed)', detail: mountLabel },
      { ok: fromData ? 'ok' : 'warn', title: 'App starts from /data (safe)', detail: fromData ? 'yes' : 'no - press Apply & repair' },
      { ok: cap ? 'ok' : 'bad', title: 'Record the real call (CAPTURE_AUDIO_OUTPUT)', detail: cap ? 'granted' : 'not granted' },
      { ok: routing ? 'ok' : 'bad', title: 'Play sound into a call (audio routing)', detail: routing ? 'granted' : 'not granted' },
      { ok: tx ? 'ok' : 'warn', title: "The phone's call-transmit output (Telephony TX)", detail: tx ? 'found' : 'not found - real voicemail may fall back to Basic mode' },
      { ok: mic ? 'ok' : 'bad', title: 'Microphone permission', detail: mic ? 'granted' : 'not granted' },
      { ok: isDefault ? 'ok' : 'warn', title: 'Default phone app', detail: isDefault ? 'Ashu Dialer' : (kv.role_dialer || 'something else') },
      { ok: contacts ? 'ok' : 'warn', title: 'Ashu Contacts installed', detail: contacts ? (kv.contacts_path || '').replace('package:', '') : 'not in this module' },
      { ok: enforce === 'log' || enforce === '' ? 'ok' : 'warn', title: 'Boot safety (privileged-permission check)', detail: enforce === '' ? 'off' : enforce }
    ];
    return { level: level, title: title, text: text, checks: checks };
  }

  // ---- demo data (a browser preview, no phone) ----------------------------------------------------------------------

  function demo(cmd) {
    if (cmd.indexOf('dialer_path=') >= 0) {
      return {
        errno: 0, err: '',
        out: [
          'dialer_path=package:/data/app/~~x/com.ashudialer.app-1/base.apk',
          'contacts_path=package:/system/app/AshuContacts/AshuContacts.apk',
          'perm_CAPTURE_AUDIO_OUTPUT=true', 'perm_MODIFY_AUDIO_ROUTING=true', 'perm_CALL_AUDIO_INTERCEPTION=true', 'perm_RECORD_AUDIO=true',
          'flags=pkgFlags=[ SYSTEM HAS_CODE UPDATED_SYSTEM_APP ] privateFlags=[ PRIVILEGED ]',
          'role_dialer=com.ashudialer.app', 'privapp_mode=log', 'mount_state=ok:direct', 'tx_count=2', 'android=15', 'sdk=35', 'device=Preview phone', 'modver=v1.0',
          'sw_ashu_module_enabled=', 'sw_ashu_module_recording=', 'sw_ashu_module_voicemail=', 'sw_ashu_module_vm_mute_mic=0', 'sw_ashu_module_set_default='
        ].join('\n')
      };
    }
    if (cmd.indexOf('ashu_fix.sh') >= 0) return { errno: 0, err: '', out: '[*] Ashu Dialer - System Mode\n[+] Default phone app and call screening set to Ashu Dialer\n[+] Completed' };
    if (cmd.indexOf('logcat') >= 0) return { errno: 0, err: '', out: 'I VoicemailEngine: Sending the greeting into the call: voice communication (confirmed)\n(preview data)' };
    return { errno: 0, err: '', out: '' };
  }

  // ---- screen ------------------------------------------------------------------------------------------------------

  function $(id) { return document.getElementById(id); }

  var toastTimer = null;
  function toast(msg) {
    var t = $('toast');
    t.textContent = msg;
    t.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.classList.remove('show'); }, 2200);
  }

  var lastKV = {};

  function renderStatus(kv) {
    var r = evaluate(kv);
    var hero = $('hero');
    hero.className = 'hero hero-' + r.level;
    $('heroIcon').textContent = r.level === 'ok' ? '\u2713' : (r.level === 'bad' ? '!' : '\u2022');
    $('heroTitle').textContent = r.title;
    $('heroText').textContent = r.text;

    var list = $('checklist');
    list.innerHTML = '';
    r.checks.forEach(function (c) {
      var li = document.createElement('li');
      var dot = document.createElement('div');
      dot.className = 'dot ' + c.ok;
      dot.textContent = c.ok === 'ok' ? '\u2713' : (c.ok === 'bad' ? '\u2715' : '!');
      var label = document.createElement('div');
      label.className = 'label';
      var b = document.createElement('b');
      b.textContent = c.title;
      var s = document.createElement('span');
      s.textContent = c.detail;
      label.appendChild(b);
      label.appendChild(s);
      li.appendChild(dot);
      li.appendChild(label);
      list.appendChild(li);
    });

    $('modVersion').textContent = kv.modver || '-';
    $('andVersion').textContent = kv.android || '-';
    $('deviceName').textContent = kv.device || '-';
    $('subtitle').textContent = r.level === 'ok' ? 'System mode is active' : 'System mode';

    var box = $('switches');
    box.innerHTML = '';
    SWITCHES.forEach(function (sw) {
      var on = switchValue(kv, sw);
      var row = document.createElement('div');
      row.className = 'switch-row';
      var label = document.createElement('div');
      label.className = 'label';
      var b = document.createElement('b');
      b.textContent = sw.title;
      var s = document.createElement('span');
      s.textContent = sw.sub;
      label.appendChild(b);
      label.appendChild(s);
      var wrap = document.createElement('label');
      wrap.className = 'switch';
      var input = document.createElement('input');
      input.type = 'checkbox';
      input.checked = on;
      input.addEventListener('change', function () { setSwitch(sw, input.checked); });
      var slider = document.createElement('span');
      slider.className = 'slider';
      wrap.appendChild(input);
      wrap.appendChild(slider);
      row.appendChild(label);
      row.appendChild(wrap);
      box.appendChild(row);
    });
  }

  function refresh() {
    var btn = $('btnRefresh');
    btn.classList.add('spin');
    return sh(statusScript()).then(function (res) {
      lastKV = parseKV(res.out);
      renderStatus(lastKV);
      btn.classList.remove('spin');
    });
  }

  function setSwitch(sw, on) {
    var cmd = 'settings put global ' + sw.key + ' ' + (on ? '1' : '0');
    sh(cmd).then(function (res) {
      if (res.errno !== 0) toast('Could not change the switch');
      else toast((on ? 'On: ' : 'Off: ') + sw.title);
      // the master switch and the default-app switch change what the status list says
      refresh();
    });
  }

  function showOut(id, text) {
    var el = $(id);
    el.textContent = text;
    el.classList.remove('hidden');
  }

  function applyAll() {
    var btn = $('btnApply');
    btn.disabled = true;
    toast('Applying...');
    sh('sh ' + MODDIR + '/ashu_fix.sh 2>&1').then(function (res) {
      btn.disabled = false;
      showOut('actionOut', res.out || res.err || '(no output)');
      toast('Done');
      refresh();
    });
  }

  function openApp(pkg, name) {
    sh('monkey -p ' + pkg + ' -c android.intent.category.LAUNCHER 1 2>&1').then(function (res) {
      if (res.errno !== 0 || /No activities found/i.test(res.out)) toast(name + ' is not installed');
      else toast('Opening ' + name);
    });
  }

  var rebootArmed = false;
  function reboot() {
    var btn = $('btnReboot');
    if (!rebootArmed) {
      rebootArmed = true;
      btn.textContent = 'Tap again to reboot';
      setTimeout(function () { rebootArmed = false; btn.textContent = 'Reboot'; }, 3000);
      return;
    }
    sh('reboot');
  }

  function collectLog() {
    toast('Collecting...');
    var script = [
      'echo "== mount layer =="',
      'sh ' + MODDIR + '/ashu_mount.sh status 2>&1',
      'echo "== status =="',
      'echo "device=$(getprop ro.product.model) android=$(getprop ro.build.version.release) sdk=$(getprop ro.build.version.sdk)"',
      'echo "privapp=$(getprop ro.control_privapp_permissions)"',
      'dumpsys package ' + PKG + ' 2>/dev/null | grep -E "CAPTURE_AUDIO_OUTPUT|MODIFY_AUDIO_ROUTING|CALL_AUDIO_INTERCEPTION|RECORD_AUDIO|pkgFlags|privateFlags" | head -n 12',
      'echo "== audio policy (telephony) =="',
      "dumpsys media.audio_policy 2>/dev/null | grep -i -E 'telephony' | head -n 12",
      'echo "== app log =="',
      'logcat -d -t 1500 2>/dev/null | grep -E "VoicemailEngine|UplinkAudio|VoicemailAudio|VoiceRecorder|VoicemailService|AppCalls:PrivRecording|PixelInCallService" | tail -n 120'
    ].join('\n');
    sh(script).then(function (res) {
      showOut('log', res.out || res.err || '(nothing logged yet - make a test call first)');
      toast('Log ready');
    });
  }

  function copyLog() {
    var el = $('log');
    var text = el.textContent || '';
    if (!text) { toast('Collect the log first'); return; }
    var done = function () { toast('Copied'); };
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(done, function () { fallbackCopy(text, done); });
    } else {
      fallbackCopy(text, done);
    }
  }

  function fallbackCopy(text, done) {
    var ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.opacity = '0';
    document.body.appendChild(ta);
    ta.select();
    try { document.execCommand('copy'); done(); } catch (e) { toast('Select the text and copy it'); }
    document.body.removeChild(ta);
  }

  function init() {
    if (!inKsu) $('notKsu').classList.remove('hidden');
    $('btnRefresh').addEventListener('click', refresh);
    $('btnApply').addEventListener('click', applyAll);
    $('btnOpenDialer').addEventListener('click', function () { openApp(PKG, 'Ashu Dialer'); });
    $('btnOpenContacts').addEventListener('click', function () { openApp(PKG_C, 'Ashu Contacts'); });
    $('btnReboot').addEventListener('click', reboot);
    $('btnLog').addEventListener('click', collectLog);
    $('btnCopy').addEventListener('click', copyLog);
    refresh();
  }

  if (typeof document !== 'undefined' && document.getElementById('hero')) {
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
    else init();
  }

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = { parseKV: parseKV, evaluate: evaluate, switchValue: switchValue, SWITCHES: SWITCHES, demo: demo, statusScript: statusScript };
  }
})();
