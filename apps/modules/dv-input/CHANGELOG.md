# Dolby Vision on this input (org.lumen.module.dvinput)

## 1.1 (versionCode 2)
- A second row, Dolby Vision black level (beta): Stock or Corrected (Lumen). Corrected: the projector's own Dolby
  Vision target aims at a 0.005 nit black instead of the stock 0.1 nit (Dolby's own default), so films whose trims
  lift the black keep it black and dark scenes keep their shadow detail; players that tone map themselves (low latency
  Dolby Vision) get the same floor from the inputs' EDID. Lumen Core keeps it in memory only (nothing is written to
  the projector), a restart without the module is stock. Stock by default until the live test decides. Needs Lumen
  Core API 11 (dv_black) and an image whose EDID bridge has the dv verbs.

## 1.0 (versionCode 1)
- One row beside the HDMI EDID version on the Picture page: Dolby Vision on this input, On (stock) or Off (HDR10),
  remembered per HDMI input. Off: the input's EDID no longer offers Dolby Vision, so the player sends HDR10 instead
  (helps when Dolby Vision blacks look gray). The input on screen reads its EDID again at once, the others when they
  come on screen. Removed or stopped: every input offers Dolby Vision again. Needs Lumen Core API 10 (Lumen Core
  hdmi_dv) on a model whose HDMI inputs offer Dolby Vision: X50 Ultra, Ultra Max, TITAN, RS30, AURA 3 Max.
