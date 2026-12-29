#!/usr/bin/env bash
# End-to-end check on a throwaway emulator: scripts/smoke-test.sh app-debug.apk
# Don't run it against your own phone. It changes settings and posts fake alerts.
set -euo pipefail
PKG=com.pennywise.app
mkdir -p smoke
trap 'adb logcat -d -b crash > smoke/crash.txt || true' EXIT

sql() { echo "$1" | adb shell run-as $PKG sqlite3 databases/ledger.db; }
post() { adb shell "cmd notification post -t '$2' $1 '$3'" > /dev/null; sleep 1; }
shot() { adb exec-out screencap -p > "smoke/$1.png"; }
open_app() { adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 6; }
expect() {
  if [ "$2" = "$3" ]; then echo "ok: $1"; else echo "FAIL: $1"; echo "  expected: $2"; echo "  got:      $3"; exit 1; fi
}

adb shell input keyevent 82
adb install "$1"
open_app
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
shot 2-transactions
read -r W H < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
adb shell input tap $((W / 2)) $((H * 93 / 100)); sleep 3; shot 3-review
adb shell input tap $((W * 5 / 6)) $((H * 93 / 100)); sleep 4; shot 4-settings
expect "no crashes" "" "$(adb logcat -d -b crash | grep $PKG || true)"
