# The Flagship models of the RS30 3.5 line (line file `rs30-flagship`)

XGIMI's RS30 3.5 line builds its 旗舰版 (Flagship) editions from one firmware, the athenathirtyfiveultramax project on
the XGIMI CDN (v1.1.42, v1.1.66, v1.2.11, v1.2.28; one .bin and one FULL zip for XR05C, XR06C and XR08C, the model chosen at
boot). Lumen models here: the RS30 Ultra Max Flagship G0155 (`devices/g0155`), the RS30 Pro Flagship G0171
(`devices/g0171`) and the RS30 Ultra Flagship G0169 (`devices/g0169`, athena35ultrafs: its xgimiconfig feature.xml and
xgimipq.db are links to the G0155 files).

What the line file holds, once for its models (on the RS30 family `vendors/xgimi/lines/rs30`):
- `rs30-flagship.toml`: the gmpf interface of the build (`hal_firmwares`, hash 3a8aa5e6, one for v1.1.42, v1.1.66, v1.1.78,
  v1.2.11 and v1.2.28);
- `rs30-flagship-vrr.menu.json`: the same with VRR at any game speed, for the G0171 and the Dangbei S9 Ultra Max;
- `rs30-flagship.menu.json`: the rows of the athena35ultramax settings tree that differ from the RS30 family menu (iris
  f/2.0 .. f/7.0 and dynamic, colour temperature with balanced, motion compensation with the original frame and its two
  Lumen options). The trees `athena35ultramax`, `athena35profs` and
  `athena35ultrafs` are the same file content. Beyond that tree (2026-12-04): the TITAN lens memory list
  (`zoom.memory` on the Smart group after the wall colour, ProjectorFocusManager 107..111 / 121: the calls of the stock
  AgileWall app, libxgimi NimbleOpt_Process in v1.1.42, v1.1.66 and v1.2.11, one store shared with AgileWall). The
  follow / rest eye choice with rest as the factory setting is the RS30 family's (`vendors/xgimi/lines/rs30`).
- `hal/stock_rows.tsv`: the light at f/5.5 and f/7 may go down here as on the X50 (`picture.iris_light`). The vendor of this line names the
  laser table of a stop by its per mille value, which the log of a G0171 has shown, and the G0171 has a second set of currents in them,
  which the cap of the app counts as well (`UnitLaserTables`).
Each model keeps its own identity, stock citations, hotspot name, firmware version and facts.
