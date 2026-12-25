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
#   write("<action>;<graphics>;<json>")          no newline, < 200 bytes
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
# Nothing is drawn: the Projector app shows its own mask on focusEvent 500 and hides it on 601.
# That holds only on the models listed below (Z9X G0082, Z9X HB G0130 / G0118 / G0148, Play 6 G0058, and since
# 2026-12-07 every RS30 (G0155 / G0170 / G0168 / G0171 / G0169, the old line G0114 / G0115 / G0124 / G0125: the vendor's multi-point
# ToF, HumanDetect SOURCE_MODE 4; the Dangbei S9 Ultra Max G0153 runs the G0171 vendor build), whose card LumenEyeGuard draws in the system language: this script sets
# sys.lumen.eyecard 1 on the vendor's multi-ToF card command and 0 when the vendor takes it down). On any other
# model (the X50 family draws its mask with the stock nativeui) the fifos are still held and drained, so the vendor
# never blocks, but every command is refused and sys.lumen.nui_fifo never reads ready: the vendor is never told that a
# mask nobody draws is up.
# Never touches a vendor service or property; the fifo directory belongs to the vendor (it is never
# created here, only waited for).
#
# Test harness only: Z9X_NUI_DIR replaces /data/vendor/tmp (init gives services a clean environment).
D=${Z9X_NUI_DIR:-/data/vendor/tmp}
F=$D/nuififo
R=$D/retnuififo
umask 077
case $(getprop ro.boot.xgimi.modelname) in
  G0082|G0130|G0118|G0148|G0058|G0155|G0170|G0168|G0171|G0169|G0153|G0114|G0115|G0124|G0125) OWN=1 ;;
  *) OWN=0 ;;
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
  log -t Z9xNui "model $(getprop ro.boot.xgimi.modelname) draws its own mask: every command refused"
fi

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
  if [ $OWN = 1 ]; then                        # reply first: gmpf waits for it under its mutex
    print -nr -- "$a;$g;ok;0" >&4
  else
    print -nr -- "$a;none;refused;1" >&4
  fi
  if [ $OWN = 1 ]; then                        # the vendor's eye card: the app draws its own (sys.lumen.eyecard)
    case $a:$g:$rest in
      1:generalGraphics:*HDNativeUI_MultTof*) setprop sys.lumen.eyecard 1 ;;
      3:generalGraphics:*) setprop sys.lumen.eyecard 0 ;;
    esac
  fi
  log -t Z9xNui "a=$a g=$g cfg=${rest#*;}"
done
