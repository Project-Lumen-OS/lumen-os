# XGIMI Play 6 (G0058)

## What a picture mode changes

Somebody who tries Movie, TV, Sport, AI or an untouched Custom on the home screen can expect next to no difference, although every choice arrives: the vendor's table has nearly the same values for them.
Office and Performance are different. They change the lamp itself, so another tint or brightness is to be expected on the home screen too.

- **The call.** For a choice the settings app of v1.7.116 sends one call to the picture, `setPictureMode` with the number in `hal/picture_modes.tsv`, and Lumen OS sends the same. The colours, the
  lamp and the motion compensation follow in the vendor. For AI both send the scene 16 after it ([lumen-aipq](../../vendors/xgimi/modules/lumen-aipq/README.md)).
- **The values.** They stand in the picture table on the partition `xgimiconfig` (`G0058/pq/xgimipq.db`), and v1.1.10 and v1.7.116 have the same rows:

  | mode | brightness, contrast, saturation, sharpness | noise reduction | motion | local contrast | colour table | lamp |
  |---|---|---|---|---|---|---|
  | Movie 1, the AI scene 16, Custom 3 as it is delivered | 50, 50, 50, 50 | 2 | 2 | 2 | 6 | the usual currents |
  | TV 7 | 50, 50, 50, 50 | 2 | 2 | 2 | 2 | the usual currents |
  | Sport 9 | 50, 50, 50, 50 | 0 | 1 | 1 | 2 | the usual currents |
  | Office 25 | 50, 50, 40, 30 | 0 | 0 | 0 | 2 | all three colours a little higher: 241, 239, 240 for red, green and blue where the usual ones are 216, 224, 219 |
  | Performance 5 | 50, 50, 50, 50 | 2 | 2 | 2 | 6 | more green, much less blue: 226, 244, 124 |

  So Movie, the AI scene and a Custom that nobody has changed are one picture, TV differs from them only in the colour table, and only Office and Performance change the light itself. It is no
  speciality of this model: in the same table of the Z9X (G0082) and of the X50 Ultra (`G0111/pq/xgimipq.db` of v1.2.54) Movie, TV, Sport, AI, Custom, Office and Performance have the same four fifties.
- **The place.** In the libraries of the vendor all of it but the lamp goes to the display that shows a video (`MI_DISP_SetPictureParam`), and apps and menus are drawn on a layer of their own (`MI_OSD`).
  The logs of Lumen OS on this model fit that: on the home screen the vendor writes `didn't connect to any video!` with every choice, and over HDMI the size of the input instead.

The currents of the lamp are from a log of Lumen OS on the home screen. That the other values do nothing there, and that they act on a film in an app, is read from the libraries and was not tried. How much of
it an eye sees nobody has compared yet. `PQCfg` in the log has the values of the table after every choice.

`MI_DISP_SetPictureParam … pParams is NULL` comes with every choice in the logs of Lumen OS, on the home screen and over HDMI. Whether a value is lost with it is not known. The logs of the stock that were
read have no choice of a mode, so they say nothing about it.
