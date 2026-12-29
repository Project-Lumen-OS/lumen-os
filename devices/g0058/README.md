# XGIMI Play 6 (G0058)

## What a picture mode changes

Somebody who tries the picture modes on the home screen sees next to nothing move, although every choice arrives. It is so by the tables of the vendor and not by a fault of the menu.

- **The call.** For a choice the settings app of v1.7.116 sends one call to the picture, `setPictureMode` with the number in `hal/picture_modes.tsv`, and Lumen OS sends the same. The colours, the
  lamp and the motion compensation follow in the vendor. For AI both send the scene 16 after it ([lumen-aipq](../../vendors/xgimi/modules/lumen-aipq/README.md)).
- **The values.** They stand in the picture table of the vendor partition, and v1.1.10 and v1.7.116 have the same rows:

  | mode | brightness, contrast, saturation, sharpness | noise reduction | motion | local contrast | colour table | lamp |
  |---|---|---|---|---|---|---|
  | Movie 1, the AI scene 16, Custom 3 as it is delivered | 50, 50, 50, 50 | 2 | 2 | 2 | 6 | the usual currents |
  | TV 7 | 50, 50, 50, 50 | 2 | 2 | 2 | 2 | the usual currents |
  | Sport 9 | 50, 50, 50, 50 | 0 | 1 | 1 | 2 | the usual currents |
  | Office 25 | 50, 50, 40, 30 | 0 | 0 | 0 | 2 | all three colours a little higher |
  | Performance 5 | 50, 50, 50, 50 | 2 | 2 | 2 | 6 | more green, much less blue |

  So Movie, the AI scene and a Custom that nobody has changed are one picture, TV differs from them only in the colour table, and only Office and Performance change the light itself. It is no
  speciality of this model: in the tables of the Z9X (G0082) and the X50 Ultra (G0111) Movie, TV, Sport, AI, Custom, Office and Performance have the same four fifties.
- **The place.** All of it but the lamp goes to the display that shows a film or an HDMI input (`MI_DISP_SetPictureParam`). Apps and menus are drawn on a layer of their own (`MI_OSD`). Over the
  home screen the vendor logs `didn't connect to any video!` with every choice, over HDMI the size of the input instead.

This is read in the firmware and in logs of Lumen OS. How much of it an eye sees over a film nobody has compared yet. `PQCfg` in the log has the values of the table after every choice.

`MI_DISP_SetPictureParam … pParams is NULL` comes with every mode, also in the stock, and is no sign of a lost choice.
