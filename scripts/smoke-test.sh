#!/usr/bin/env bash
# End-to-end check on a throwaway emulator: scripts/smoke-test.sh app-debug.apk
# Don't run it against your own phone. It changes settings and posts fake alerts.
set -euo pipefail
PKG=com.pennywise.app
mkdir -p smoke
trap 'adb logcat -d -b crash > smoke/crash.txt || true; head -40 smoke/crash.txt' EXIT

sql() { echo "$1" | adb shell run-as $PKG sqlite3 databases/ledger.db; }
post() { adb shell "cmd notification post -t '$2' $1 '$3'" > /dev/null; sleep 1; }
shot() { adb exec-out screencap -p > "smoke/$1.png"; }
open_app() { adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 6; }
screen() { adb exec-out uiautomator dump /dev/tty; }
shows() {
  for _ in 1 2 3 4 5 6; do
    if screen | grep -qF "$1"; then echo "ok: screen shows \"$1\""; return; fi
    sleep 2
  done
  echo "FAIL: screen doesn't show \"$1\". It shows:"; screen | grep -oE ' text="[^"]+"' || true; exit 1
}
tap() {
  read -r x1 y1 x2 y2 < <(screen | grep -oE "text=\"$1\"[^>]*bounds=\"[^\"]+\"" | tail -1 | grep -oE '[0-9]+' | tail -4 | paste -sd' ')
  adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); sleep 2
}
expect() {
  if [ "$2" = "$3" ]; then echo "ok: $1"; else echo "FAIL: $1"; echo "  expected: $2"; echo "  got:      $3"; exit 1; fi
}

adb shell input keyevent 82
adb install "$1"
open_app
shows 'Automatic capture is off'
shot 1-first-run

# Fake alerts come from the shell app. The first is sent before that app is chosen.
adb shell cmd notification allow_listener $PKG/.AlertListener
sleep 3
post early 'DBS' 'You paid SGD 99.00 to IGNORED SHOP.'
sleep 2
expect "apps you have not chosen are not recorded" "0" "$(sql 'SELECT COUNT(*) FROM tx;')"

sql "INSERT INTO tracked VALUES('com.android.shell');"
post a 'DBS' 'You paid SGD 12.50 to KOUFU.'
post a 'DBS' 'You paid SGD 12.50 to KOUFU.'
post b 'UOB' 'A transaction of SGD 48.20 was made with your UOB Card ending 1234 on 28/12/26 at FAIRPRICE FINEST.'
post c 'PayLah!' 'You have received SGD 40.00 from JOHN TAN via PayNow.'
post d 'DBS' 'Your OTP is 123456 for a transaction of SGD 50.00 at SHOPEE'
post e 'OCBC' 'PayNow SGD 12.00 KOPI UNCLE'
sleep 3

expect "payments recorded once each" \
  "1250|OUT|KOUFU|Food & drink;4820|OUT|FAIRPRICE FINEST|Groceries;4000|IN|JOHN TAN|Income" \
  "$(sql 'SELECT minor, direction, counterparty, category FROM tx ORDER BY id;' | tr -d '\r' | paste -sd';')"
expect "only the unclear alert is up for review" "PayNow SGD 12.00 KOPI UNCLE" "$(sql 'SELECT text FROM review;' | tr -d '\r')"
expect "one-time password not stored" "0" "$(sql "SELECT COUNT(*) FROM tx WHERE raw LIKE '%123456%';")"

adb shell am force-stop $PKG
open_app
# After a restart the app catches up on alerts still showing. By now that includes the S$99.00
# one, whose app has since been chosen. The others must not be counted twice: 12.50 + 48.20 + 99.00
shows 'S$159.70'
shows 'FAIRPRICE FINEST'
shot 2-transactions
tap Review
shows 'PayNow SGD 12.00 KOPI UNCLE'
shot 3-review
tap Settings
shows 'Only the apps you choose below are read'
shot 4-settings
tap Transactions
tap KOUFU
shows 'Original alert'
shot 5-edit
expect "no crashes" "" "$(adb logcat -d -b crash | grep $PKG || true)"
