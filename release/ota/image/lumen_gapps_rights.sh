#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The Google apps behind a start, nobody waits (/system/etc/lumen/lumen_gapps_rights.sh, service lumen_gapps_rights at sys.boot_completed=1, on every
# model with an add-on): what a start with or without the add-on leaves to be put right.
# Android gives the default permissions of an image (etc/default-permissions) once for each ro.build.fingerprint, at the
# first start with it. A start without the add-on (slow, damaged, off) takes the Google apps out of PackageManager, and when
# they are back they are new apps without a permission; that first start may have been the one without them, too. On the
# Z9X HB, the Z9X and the Play 6 the fingerprint is the one of the base, so not even an update repaired it: the remote
# service of Android TV crashed for want of BLUETOOTH_CONNECT, over and over (nine projectors in the problem reports).
#   with the add-on: the lists in the add-on's own etc/default-permissions are asked again, once for each build and after
#     each start without it. As Android does it: what the user or a policy has decided stays, only what nobody has
#     decided and the app asks for is given. Apps that PARKED names are switched on again first.
#   without it: an updated Google app stays in /data as an ordinary app. Two of them cannot run without the rights of a
#     system app and crash at every start: Google Play services (its provider for all users; that crash can take
#     system_server with it) and the remote service. They are switched off and written into PARKED, each once: an app
#     that the user switches on again stays on. The same goes for Play services that somebody has installed by hand in
#     a trial of Lumen OS Live without Google. microG has the same package name, but not that provider, and is left alone.
#   an add-on in a file (ro.lumen.gapps.place=data, lumen_gapps_addon.sh): the start is complete, so its count goes. What an unpacking that was cut off has left goes too. When the user has
#     switched Google services off (gapps_state/unwanted), the file goes, and with it those of its apps that stayed in /data as ordinary ones after an update. Their names
#     were written down while the add-on was there (gapps_state/apps), so no other app is ever taken away. What fails is tried again behind the next start.
# sys.lumen.gapps_addon.rights says what it did, for a problem report: same | given:<n> | parked:<n> | left | failed.
TAG=lumen_gapps_addon
R=${Z9X_ROOT:-}        # empty on the projector, a folder of the test in :ota-image
M=$R/mnt/lumen_gapps_addon
RIGHTS=$R/data/lumen/gapps_rights   # "<ro.lumen.build_id> <shared signal>": 'rights' is done with this build, and no start since then was without the add-on
PARKED=$R/data/lumen/gapps_parked   # the apps that 'rights' has switched off, one in a line
IMG=$R/data/lumen/gapps.img         # an add-on in a file
STATE=$R/data/lumen/gapps_state     # and what belongs to it
PLACE=$(getprop ro.lumen.gapps.place)

say() { log -t "$TAG" "$*"; }
pk() { cmd package "$@" < /dev/null 2>/dev/null; }
# named PACKAGE: whether PARKED has it
named() {
  [ -e "$PARKED" ] || return 1
  while read -r x; do [ "$x" = "$1" ] && return 0; done < "$PARKED"
  return 1
}
# has LIST PACKAGE: whether the output of 'list packages' names exactly this package
has() { case "$1
" in *"package:$2
"*) return 0 ;; esac; return 1; }
# LISTS: "<package> <permission>..." for each package of the default-permissions files
LISTS='
BEGIN { RS = ">" }
/<!--/ { remark = 1 }
remark { if (/--$/) remark = 0; next }
/<exception[ \t\n]/ { app = match($0, /package="[A-Za-z0-9_.]+"/) ? substr($0, RSTART + 9, RLENGTH - 10) : ""; next }
/<\/exception$/ { app = ""; next }
/<permission[ \t\n]/ && app != "" && match($0, /name="[A-Za-z0-9_.]+"/) {
  if (!(app in all)) name[++n] = app
  all[app] = all[app] " " substr($0, RSTART + 6, RLENGTH - 7)
}
END { for (i = 1; i <= n; i++) print name[i] all[name[i]] }'
# OPEN: those permissions of "want" that the app asks for and nobody has decided, out of its dumpsys package; "!" when that said nothing
OPEN='
/permissions:$/ { asks = $1 == "requested"; next }
/^ *User [0-9]+:/ { asks = 0 }
{ key = $1; sub(/:$/, "", key) }
asks { asked[key] = 1; next }
/: granted=/ { if (/granted=true/ || /USER_SET|USER_FIXED|POLICY_FIXED|SYSTEM_FIXED/) decided[key] = 1 }
END {
  if (!NR) print "!"
  n = split(want, w, " ")
  for (i = 1; i <= n; i++) if ((w[i] in asked) && !(w[i] in decided)) print w[i]
}'
# unpark: 0 = every app of PARKED is on again (or is not there any more)
unpark() {
  [ -e "$PARKED" ] || return 0
  off=$(pk list packages -d --user 0) || return 1
  while read -r p; do has "$off" "$p" && pk default-state --user 0 "$p" > /dev/null; done < "$PARKED"
  off=$(pk list packages -d --user 0) || return 1
  while read -r p; do has "$off" "$p" && return 1; done < "$PARKED"
  say "on again: $(echo $(cat "$PARKED"))"
  rm -f "$PARKED"
}
# give: the default permissions of the add-on; 0 = nothing is left to do
give() {
  given=0 left=0
  set --
  for f in "$M"/product/etc/default-permissions/*.xml; do [ -f "$f" ] && set -- "$@" "$f"; done
  [ $# -gt 0 ] || return 0
  lists=$(awk "$LISTS" "$@" 2>/dev/null)
  while read -r p want; do
    [ -n "$p" ] || continue
    for q in $(dumpsys package "$p" < /dev/null 2>/dev/null | awk -v want="$want" "$OPEN"); do
      if [ "$q" != "!" ] && pk grant --user 0 "$p" "$q" > /dev/null; then given=$((given + 1)); say "given: $p $q"
      else left=$((left + 1)); say "not given: $p $q"; fi
    done
  done <<EOF
$lists
EOF
  [ $left = 0 ]
}
# park: see above. What is switched off is asked again after 12 s, for PackageManager writes it down after 10, and a
# system_server that fell in between has forgotten it; three times at most
park() {
  for try in 1 2 3; do
    todo=
    on=$(pk list packages -3 -e --user 0 com.google.android) || return 1
    for p in com.google.android.gms com.google.android.tv.remote.service; do
      has "$on" "$p" || continue
      named "$p" && continue
      [ "$p" != com.google.android.gms ] || dumpsys package "$p" < /dev/null 2>/dev/null | awk '/SingletonComponentRouterProvider/ { found = 1 } END { exit !found }' || continue
      pk disable-user --user 0 "$p" > /dev/null
      todo="$todo $p"
    done
    [ -n "$todo" ] || return 0
    sleep 12
    off=$(pk list packages -d --user 0) again=
    for p in $todo; do
      has "$off" "$p" || { again=1; continue; }
      echo "$p" >> "$PARKED" && parked=$((parked + 1)) && say "switched off, it cannot run without the add-on: $p"
    done
    [ -n "$again" ] || return 0
  done
  return 1
}

# names: the packages whose first version is a file of the add-on. PackageManager has "package:<path>=<name>" for each, and the path of an updated one is the one in the image only with --factory-only
NAMES='
part == 1 { if (NF == 3 && $3 ~ /\.apk$/) ours["/" $3] = 1; next }
/^package:/ {
  path = substr($0, 9); name = path
  sub(/^.*=/, "", name); path = substr(path, 1, length(path) - length(name) - 1)
  for (o in ours) if (length(path) >= length(o) && substr(path, length(path) - length(o) + 1) == o) { print name; next }
}'
names() {
  pk list packages -f --factory-only --user 0 | awk "$NAMES" part=1 "$M/MANIFEST" part=2 - 2>/dev/null > "$STATE/apps.new"
  if [ -s "$STATE/apps.new" ]; then mv -f "$STATE/apps.new" "$STATE/apps"; else rm -f "$STATE/apps.new"; return 1; fi
}
# leave: the user does not want them any more, and this start is without them; 0 = nothing of them is left
leave() {
  rm -f "$IMG" "$STATE/whole" || return 1
  if [ -e "$STATE/apps" ]; then
    there=$(pk list packages -3 --user 0) || return 1
    while read -r p; do
      has "$there" "$p" || continue
      if pk uninstall "$p" > /dev/null; then say "gone: $p"; else say "cannot be taken away: $p"; return 1; fi
    done < "$STATE/apps"
  fi
  rm -f "$STATE/apps" "$STATE/off" "$PARKED" "$RIGHTS" "$STATE/unwanted"
}

word=$(getprop sys.lumen.gapps)
case "$word" in ''|builtin) exit 0 ;; esac    # Google is a part of the image
mkdir -p "${RIGHTS%/*}" 2>/dev/null
this="$(getprop ro.lumen.build_id) $word"
was=; read -r was 2>/dev/null < "$RIGHTS"
did=same parked=0 gone=
if [ "$PLACE" = data ]; then
  rm -f "$STATE/count"
  rm -f "$IMG.new"
  case "$word" in
    mounted:*) if [ "$was" != "$this" ]; then names || say "the names of the apps are not known"; fi ;;
    *) if [ -e "$STATE/unwanted" ]; then if leave; then gone=yes; else gone=no; fi; fi ;;
  esac
fi
case "$word" in
  mounted:*)
    if ! unpark; then did=failed
    elif [ "$was" != "$this" ]; then if give; then did=given:$given; else did=failed; fi; fi ;;
  *)
    rm -f "$RIGHTS"   # the reader does it too, if it gets that far
    if ! park || [ "$gone" = no ]; then did=failed; elif [ $parked -gt 0 ]; then did=parked:$parked; elif [ "$gone" = yes ]; then did=left; fi ;;
esac
case "$did" in given:*) echo "$this" 2>/dev/null > "$RIGHTS" ;; esac
setprop sys.lumen.gapps_addon.rights "$did"
exit 0
