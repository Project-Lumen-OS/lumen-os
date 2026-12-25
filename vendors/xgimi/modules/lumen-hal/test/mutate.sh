#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the lumen-hal host tests: each edit below lets a vendor call leave the main thread (one per entry
# of AidlTransport, and a refusal that comes only after the service lookup); test/run.sh must turn red on each and pass
# unmutated.
#   sh vendors/xgimi/modules/lumen-hal/test/mutate.sh
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_hal_mut.XXXXXX")
trap 'rm -rf "$W"' EXIT
PASS=0
FAIL=0
setup() {
  rm -rf "$W/t"; mkdir -p "$W/t/vendors/xgimi/modules/lumen-gmpf/test/wire" "$W/t/apps/core"
  cp -R "$HERE" "$W/t/vendors/xgimi/modules/" && cp -R "$G/apps/core/lumen-testkit" "$W/t/apps/core/"
  cp -R "$G/vendors/xgimi/modules/lumen-gmpf/test/wire/stubs" "$W/t/vendors/xgimi/modules/lumen-gmpf/test/wire/"
}
# name file old new: replace the one occurrence of old (an edit that finds it 0 or 2+ times is a broken mutant)
mut() {
  setup
  name=$1
  if ! python3 -B - "$W/t/$2" "$3" "$4" <<'PY'
import sys
p, old, new = sys.argv[1:]
s = open(p, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit("edit: %r found %d times" % (old, s.count(old)))
open(p, "w", encoding="utf-8").write(s.replace(old, new))
PY
  then FAIL=$((FAIL + 1)); echo "FAIL $name (edit not applied)"; return; fi
  if sh "$W/t/vendors/xgimi/modules/lumen-hal/test/run.sh" > "$W/out" 2>&1; then
    FAIL=$((FAIL + 1)); echo "FAIL $name survived"
  else
    PASS=$((PASS + 1)); echo "ok   $name ($(grep -m1 -E 'FAIL|error' "$W/out" | cut -c1-90))"
  fi
}
T=vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java
setup
if sh "$W/t/vendors/xgimi/modules/lumen-hal/test/run.sh" > "$W/out" 2>&1; then PASS=$((PASS + 1)); echo "ok   unmutated passes"
else FAIL=$((FAIL + 1)); echo "FAIL unmutated copy is red"; tail -5 "$W/out"; fi

mut call_on_main $T 'if (Looper.getMainLooper().isCurrentThread()) throw new RemoteException("vendor call' 'if (false) throw new RemoteException("vendor call'
mut register_on_main $T 'if (Looper.myLooper() == Looper.getMainLooper()) throw' 'if (false) throw'
mut send_on_main $T '        if (Looper.getMainLooper().isCurrentThread()) throw new RemoteException("callback registration' '        if (false) throw new RemoteException("callback registration'
mut call_refused_after_lookup $T '        if (Looper.getMainLooper().isCurrentThread()) throw new RemoteException("vendor call on the main thread refused");
        if (c.iface() == null) throw new IllegalStateException(c.method() + " is a meta call of the guard");
        offer(c);
        IBinder b = need(c.iface());' '        if (c.iface() == null) throw new IllegalStateException(c.method() + " is a meta call of the guard");
        offer(c);
        IBinder b = need(c.iface());
        if (Looper.getMainLooper().isCurrentThread()) throw new RemoteException("vendor call on the main thread refused");'
# the call gate of a model (offered): asked by every entry, before the lookup
mut call_gate_open $T '        if (!offered(c)) throw new NotOffered(' '        if (false) throw new NotOffered('
mut call_gate_skipped $T '        offer(c);
        IBinder b = need(c.iface());
        return deliver(b, c.iface(), c, a, r);' '        IBinder b = need(c.iface());
        return deliver(b, c.iface(), c, a, r);'
# the per-interface guard (Service.guard): an interface's own version and hash rule, never the transport's
mut own_version_ignored $T 'if (v != (own == null ? version : own.version) ||' 'if (v != version ||'
mut own_rule_ignored $T '!(own == null ? rule : own.rule).accepted(h, fw)' '!rule.accepted(h, fw)'
mut own_guard_for_all $T 'Guard own = i.guard();' 'Guard own = null;'
echo "mutate: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
