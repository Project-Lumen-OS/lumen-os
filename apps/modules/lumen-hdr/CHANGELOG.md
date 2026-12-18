# Lumen HDR (Store module)

- 1.1: on an image whose Lumen Core loads kernel modules (Core API 7), Lumen Core loads Lumen
  HDR, now a client of the Lumen kernel hub, and loads it again after every power-on until Off: no debugging settings,
  no prompt. Older images keep the 1.0 way (network + Rooted debugging once per power-on). Off or removing the module
  gives the stock picture back.
- 1.0: first Store version, free, off until switched on. Lumen's own HDR10 tone curve
  as a kernel module (source public, GPL-2.0: vendors/<vendor>/modules/lumen-hdr-mt9681/kernel): mid tones a little
  brighter, highlights rolled off up to the film's own peak (MaxCLL). Root once per power-on only through the unit's own
  network + Rooted debugging; Off, a restart or removing the module gives the stock picture back. Runs on the
  projectors and firmware it was proven on (the vendor module's table: today the X50 line on stock v1.3.38).
- 1.2: the row stands beside the projector's own HDR row in the professional settings (with a
  Lumen OS whose Lumen Core reads module places; an older one keeps it at the end of the Picture page).
