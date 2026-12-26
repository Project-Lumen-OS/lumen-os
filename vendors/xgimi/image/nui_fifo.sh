#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Z9X NUI fifo server (/system/etc/xgimi/lumen_nui_fifo.sh, 0755). v6.2b. Started by lumen_nui_fifo.rc as two
# background root services (class main, never 'exec'), so it cannot block init.
# mksh + toybox only (on the device /system/bin/sh is mksh: 'read -n' and 'print' are mksh builtins).
#
# Why (verified on the device): the stock reader of the vendor
# native-UI fifo, /system/bin/nativeui, is not on the GSI. libxgimi Msrv_System_Control::nuiCommand
# (gmpf_main) does, under one mutex:
#   open("/data/vendor/tmp/nuififo", O_WRONLY)   BLOCKS until a reader exists (40 x 100 ms retries
#                                                 only when the file is missing)
#   ioctl(FIONREAD) until 0                       waits until the previous command was READ
#   write("<action>;<graphics>;<json>")          no newline, up to 1023 bytes
#   select(retnuififo, 5 s); read <= 200          success when the reply contains ";0"
# Eye protection (focusEvent 500 -> nativeShowUIHD), IGmpf 148, the HD UI watchdog and AK/AL
# native-UI steps all call it. Without a reader the calling vendor thread hangs until reboot.
#
#   lumen_nui_fifo.sh        (service lumen_nui_fifo) creates both fifos if missing, holds both open O_RDWR (an
#                     O_RDWR open of a fifo never blocks and counts as a reader and a writer, so
#                     gmpf never blocks in open() and never gets EPIPE), drains every command at
#                     once and answers "<action>;<graphics>;ok;0" (stock format '%d;%s;%s;%d').
#                     Then: setprop sys.lumen.nui_fifo ready (the Projector app sends 148/152/114/115 only
#                     while it reads "ready"; init sets "down" while this service restarts).
#   lumen_nui_fifo.sh hold   (service lumen_nui_hold) only holds both fifos open: a second reader, so a
#                     restart of lumen_nui_fifo never leaves gmpf_main (which does NOT ignore SIGPIPE) with
#                     a reader-less fifo. It never reads; lumen_nui_fifo drains what queued meanwhile.
# Nothing is drawn here: this script says in sys.lumen.eyecard what the vendor asks for, and an app of Lumen covers the picture.
#
#   1      its card is up: somebody is near the lens, and the vendor turns its light down by itself
#          "1;generalGraphics;...HDNativeUI_MultTof.bmp..." of the multi-point ToF (HumanDetect.ini SOURCE_MODE 4)
#   0      its card is down again: "3;generalGraphics; "
#   A camera asks for its card with the picture HDNativeUI.bmp, and for a grey one (HDNativeUI_Light.bmp, "2;generalGraphics;...") when it
#          is too dark to see whether somebody is still there. Both are only answered: the app has grey from the start (EyeRequest)
#   mask   it wants the silhouette of somebody: "2;protectEyesGraphics;{...,"Points":[{"x":..,"y":..,"w":..,"h":..},...]}", again with
#          each move. The light stays on, so nobody protects the eyes but the app that covers the picture (SOURCE_MODE 5 and 6)
#   clear  nobody is there: the same with "Points":[], or "0;protectEyesGraphics;..." at the start of the detector and before the
#          first silhouette. After it this word also says that the detector is one that relies on us
#
# Whatever is not clearly an empty list is somebody: a list that the vendor cut off at its 1023 bytes, too. The word of a reader
# that died stays, and what the vendor asked meanwhile waits in the fifo (lumen_nui_hold). It is written only when it changes: the vendor
# waits for this script before it looks at the next picture of its sensor. mask and clear are written before the answer, so they are
# there when the focus event comes. For its card the vendor gets the answer first, because it dims the light after it.
#
# The Projector app shows its window by the vendor's focus events and by "mask" (eye/EyeRequest); on the MT9681 family LumenEyeGuard
# shows it by this property alone. That holds only on a model whose window Lumen draws, in the system language:
# ro.lumen.cap.eye_card is "lumen" ([capabilities] in its model.toml or its family). On any
# other model (the MT9681 projectors draw their mask with the stock nativeui), and on a projector that
# the image is not for (ro.lumen.models), the fifos are still held and drained, so the vendor never blocks, but every command is
# refused and sys.lumen.nui_fifo never reads ready: the vendor is never told that a mask nobody draws is up.
# Never touches a vendor service or property; the fifo directory belongs to the vendor (it is never
# created here, only waited for).
#
# Test harness only: Z9X_NUI_DIR replaces /data/vendor/tmp (init gives services a clean environment).
D=${Z9X_NUI_DIR:-/data/vendor/tmp}
F=$D/nuififo
R=$D/retnuififo
umask 077
model=$(getprop ro.boot.xgimi.modelname)
OWN=0
case " $(getprop ro.lumen.models) " in
  *" ${model:-none} "*) [ "$(getprop ro.lumen.cap.eye_card)" = lumen ] && OWN=1 ;;
esac

n=0
while [ ! -d "$D" ]; do                       # vendor init creates it (mt_tmp); wait, never mkdir
  [ $n -eq 0 ] && log -t Z9xNui "waiting for $D"
  n=$((n + 1))
  sleep 1
done

if [ "$1" = hold ]; then
  while [ ! -p "$F" ] || [ ! -p "$R" ]; do sleep 1; done
  exec 3<>"$F" || exit 1
  exec 4<>"$R" || exit 1
  log -t Z9xNui "holder: both fifos held"
  # mksh keeps fds 3/4 close-on-exec: only this shell holds them, not the sleep children
  while :; do sleep 3600; done
fi

[ -p "$F" ] || { rm -f "$F"; mkfifo -m 600 "$F" || exit 1; }
[ -p "$R" ] || { rm -f "$R"; mkfifo -m 600 "$R" || exit 1; }
exec 3<>"$F" || exit 1
exec 4<>"$R" || exit 1
if [ $OWN = 1 ]; then
  setprop sys.lumen.nui_fifo ready
  log -t Z9xNui "ready: $F and $R held"
else
  setprop sys.lumen.nui_fifo refused
  log -t Z9xNui "Lumen draws no eye card on model $model: every command refused"
fi

tell() { [ "$card" = "$told" ] || setprop sys.lumen.eyecard "$card"; told=$card; }
card=$(getprop sys.lumen.eyecard)               # the last word of the reader before this one, empty on every boot
while :; do
  c=
  # mksh 'read -n N' returns as soon as any bytes are available (verified on the device with a
  # pipe); this fd is also our own writer, so it never sees EOF and simply blocks while idle.
  IFS= read -r -n 1024 c <&3
  [ -n "$c" ] || { sleep 1; continue; }
  case $c in
    *\;*) a=${c%%;*}; rest=${c#*;}; g=${rest%%;*} ;;
    *) a=0; g=; rest= ;;
  esac
  case $a in ''|*[!0-9]*) a=0 ;; esac
  case $g in *[!A-Za-z0-9_]*) g=x ;; esac
  was=$card
  if [ $OWN = 1 ]; then
    case $a:$g:$rest in                         # what the vendor asks for
      1:generalGraphics:*HDNativeUI_MultTof*) card=1 ;;
      3:generalGraphics:*) [ "$card" != 1 ] || card=0 ;;        # other pictures of the vendor go this way too
      2:protectEyesGraphics:*'"Points":[]'*) card=clear ;;
      2:protectEyesGraphics:*) card=mask ;;
      *:protectEyesGraphics:*) card=clear ;;
    esac
    told=$was
    [ "$g" != protectEyesGraphics ] || tell
    print -nr -- "$a;$g;ok;0" >&4               # gmpf waits for it under its mutex
    tell
  else
    print -nr -- "$a;none;refused;1" >&4
  fi
  # a silhouette that only moves is no news
  [ "$g$card" = "protectEyesGraphics$was" ] || log -t Z9xNui "a=$a g=$g cfg=${rest#*;}"
done
