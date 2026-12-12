#!/usr/bin/env bash
set -euo pipefail
APK="$1"
PKG=tw.idv.christorng.autoandroid
COMPONENT="$PKG/li.gkd.app.MainActivity"
adb install -r "$APK"
adb shell input keyevent 82
adb logcat -c
dump_ui() {
  adb shell uiautomator dump /sdcard/autoandroid-smoke.xml >/dev/null
  adb pull /sdcard/autoandroid-smoke.xml /tmp/autoandroid-smoke.xml >/dev/null
}
tap_agree() {
  python3 - <<'PY'
import re, xml.etree.ElementTree as ET, subprocess
for n in ET.parse('/tmp/autoandroid-smoke.xml').iter('node'):
    if n.get('text', '').strip().lower() == 'agree':
        x1,y1,x2,y2 = map(int,re.findall(r'\d+',n.attrib['bounds']))
        subprocess.check_call(['adb','shell','input','tap',str((x1+x2)//2),str((y1+y2)//2)])
        break
PY
}
check_home() {
  dump_ui
  if grep -qi 'Crash reports\|SecurityException\|Permission denied (missing INTERNET permission' /tmp/autoandroid-smoke.xml; then
    cat /tmp/autoandroid-smoke.xml
    return 1
  fi
  grep -q 'AutoAndroid' /tmp/autoandroid-smoke.xml
  adb shell pidof "$PKG"
}
trap 'adb logcat -d -v threadtime > dist/smoke-logcat.txt || true' EXIT
adb shell am start -W -n "$COMPONENT"
sleep 8
for i in 1 2 3 4; do
  dump_ui
  tap_agree
  sleep 3
done
check_home
adb shell am force-stop "$PKG"
adb shell am start -W -n "$COMPONENT"
sleep 10
check_home
adb shell am force-stop "$PKG"
adb shell am start -W -n "$COMPONENT"
sleep 10
check_home
adb logcat -d -v threadtime > dist/smoke-logcat.txt
if grep -E 'UncaughtExceptionHandler|Permission denied \(missing INTERNET permission\?\)' dist/smoke-logcat.txt; then
  exit 1
fi
