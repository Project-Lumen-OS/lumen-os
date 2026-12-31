# Lumen OS guide for the XGIMI Z9X

English | [Русский](ru.md)

How to use the projector with Lumen OS. Other XGIMI projectors have the same menu, with the rows that fit them. How to install the system is in the
[install guide](../install/hidl/en.md).

## Remote

| Key | Press | Hold |
|---|---|---|
| Gear | the quick menu | the game menu while a game runs over HDMI, else the Android TV settings |
| Focus | autofocus | manual focus |
| Source | choose the input: HDMI 1, HDMI 2 or the home screen | |
| Keystone (lens), if your remote has it | the Keystone page of the menu | |
| Microphone | a hint on how to talk | the voice assistant while held (with Google speech recognition) |
| Picture mode, picture settings, brightness (the remote of the RS30 and some others) | that page of the projector menu | |
| Four diamonds | all apps | |
| Ambient | the living-sky screensaver | |
| App keys (iQIYI, bilibili) | the app you gave them | |
| Power | menu: turn off screen, sleep, power off, restart, sleep timer | sleep: the lamp goes off at once |

Give the app keys any app in "All settings > General > Remote buttons".

The microphone key wakes a sleeping projector too: it opens the search, and you hold the key once more to speak.

A remote that sleeps connects by itself at its first key. If you want the projector to remind you of a remote that did not
connect within a minute, turn on "Show the remote reminder at start" in All settings, General. It is off as it comes, and
pairing works the same without it. Versions up to 25 December 2026 have "Don't ask to reconnect the remote" there instead.

## Voice assistant

The microphone is used only for voice, only when you press the voice button. Nothing listens in the background.

Hold the mic button, speak, then let go. A dark capsule with a colour wave comes down from the top, with the words
the projector heard under it. The projector understands by itself:

- apps: "open YouTube", "launch Kinopoisk";
- sound: "louder", "quieter", "volume 30", "mute", "unmute";
- playback: "pause", "play", "next", "previous";
- the projector: "go home", "focus", "keystone", "sound settings", "brightness", "settings";
- "what time is it";
- search: "find Interstellar", "I want to watch The Office", "cats on YouTube".

Anything else is searched in Lumen Home. The projector understands the commands itself and sends them nowhere.

In "All settings > General" you choose the speech language (when its language pack is missing, the assistant offers to
download it), "Speak replies" and "Gemini voice". The Gemini voice comes with your own Gemini API key from
aistudio.google.com; only the reply text goes to Google. Without a key the device voice answers.

The assistant is on every XGIMI projector with Lumen OS and on the Dangbei S9 Ultra Max. On the X50, TITAN, RS30, MIRA,
AURA and the S9 it comes with the first version after 25 December 2026. It needs speech recognition, which
comes with the Google add-on or with an app of yours; without it the button opens Lumen Home search.

## Quick menu

The gear opens a card with tiles. Each tile opens its page, Back returns to the tiles. The two round buttons at the top are
the pencil and All settings. Everything else on the card is yours to choose.

- **A tile that is there already**: hold OK on it, then move it, remove it or give it another look. On eye protection and on
  settings with several options, such as the theme, a held OK opens their list as before, and "Move or remove tile" is its last
  line. For a slider such as brightness press the pencil, go to it on the card and press OK.
- **A new tile**: the pencil opens the list of everything that can be a tile: network, theme, each HDMI input, each installed
  app, every setting and the rows of Lumen Store add-ons. It begins with what people add most. Right goes to the next
  section, Search finds a tile by its name.
- **The card is full**: choose the tile that the new one replaces. Back leaves everything as it was, and the tile that went is
  the first in the list.
- **All as it was**: "Reset to default" at the bottom of the list. The short way is over the top: press Up three times.

An app that you remove takes its tile with it. If you install it again, the tile is back in its place, unless you have
filled the card in the meantime: then it is in the list. Theme and network are in
All settings as well, under General and Network.

What the tiles open:

- **Focus**: autofocus now, manual focus, smart autofocus.
- **Keystone**: auto keystone now, "Fit to screen now", manual keystone by corners, optical zoom,
  picture rotation, reset. Below: real-time keystone, keystone at power-on, fit to screen and obstacle
  avoidance.
- **Brightness**: levels 1-10. Press Right twice at 10 for Boost.
- **Picture**: picture mode, brightness, contrast, saturation, sharpness, color temperature, motion
  smoothing, AI contrast, super resolution, Ultra 120 Hz, professional settings, reset. While HDMI is on
  screen, the HDMI settings are here too.
- **Sound**: Harman Kardon or DTS Virtual:X, sound mode, equalizer, volume leveling, eARC.
- **Input**: the same input chooser as the Source key.
- **Projection**: automatic, table, ceiling, rear projection.
- **Game mode**: HDMI only. Game mode, game speed, auto game mode, consoles.
- **Eye protection**: the projector blanks the picture when someone stands in front of the lens. The X50 and TITAN can
  darken only the place where the person stands, on the RS 20 the whole picture goes black. Back or OK brings it back.
  Nobody has tried it on an RS 20 or a T10 yet. It does not work yet on the MIRA, AURA and JMGO, and their menu does not show
  it: do not look into the lens.
- **All settings**: every setting of the projector on one page, General first.

## Fitting the picture to the screen

If the picture is bigger than the screen or not straight, you do not have to move the projector:

1. "Keystone > Fit to screen now": the projector finds the screen frame and fits the picture.
2. "Keystone > Optical zoom and shift": the lens makes the picture smaller or bigger without losing sharpness. Where Size and Position
   stand at the top, OK switches between them: on Position the arrows move the picture, and on projectors with a lens shift the lens itself.
   The Dangbei S9 Ultra Max also has the lens shift as a row of its own, "Keystone > Lens shift".
3. "Keystone > Picture rotation": Left and Right in 0.5° steps when the picture is slightly tilted.
4. "Keystone > Manual keystone": each corner on its own.

On all these pages holding the gear resets: the zoom, the corners, or the angle back to the one you started with.

"Restore screen to default" puts the keystone and the rotation back.

Auto keystone and "Fit to screen" change the zoom again.

## Professional picture settings

"Picture > Professional settings", as in XGIMI's stock firmware:

- **White balance**: red, green and blue gain and offset (2-point) and 11 brightness levels (11-point).
- **Color space**: native, BT.2020, Adobe RGB, DCI-P3, Rec.709.
- **Color optimization** and **color correction**: hue, saturation and lightness of seven colors (red,
  green, blue, cyan, magenta, yellow, skin tone).
- **Gamma**: the curve of the signal (BT.1886 for SDR, HLG, ST.2084 for HDR) or a manual value 1.8-2.6.
- **HDR dynamic tone mapping** (HDR10 only), **local** and **dynamic contrast**, **dynamic black
  level enhancement**.
- **Original frame rate**: shows video at its own frame rate. It turns Ultra 120 Hz off, and motion
  smoothing stays as it is while it is on.
- **Noise reduction**.
- **Reset professional settings**.

The projector itself keeps the values, as on stock.

## HDMI

Choose the input with the Source key or the Input tile. While HDMI is on screen, Picture also has:

- **Color range**: auto, full, limited. Change it when black looks grey or shadows are crushed.
- **HDMI mode**: "Compatible" (HDMI 1.4) or "Enhanced" (HDMI 2.0, 4K 60 Hz). The source reconnects. If
  the picture disappears, choose "Compatible".

Both values belong to the input on screen.

In "All settings > Input source > HDMI input options > Source at power-on" choose HDMI 1 or HDMI 2 to have that input open right after
power-on. If a device switched the projector on through HDMI-CEC, its own input opens.

## Files

"Files" is on the Lumen Home apps page and in the app list of any launcher. It shows the projector's
storage and any USB stick plugged in.

- OK opens a folder, Back goes one level up.
- Videos and music open in the player you chose (Lumen Play, VLC). Without one, in the built-in player: OK
  pauses, Left and Right jump 10 seconds (30 while held), Back exits.
- Photos open full screen, Left and Right go through the folder.
- An `.apk` file installs as an app: OK, then confirm.
- Holding OK on a file or folder opens a menu: open, copy to the projector's storage or a stick, delete.

## Apps

Without Google services, apps come from a USB stick: "Lumen Home > Files", the stick, the `.apk` file, OK.

Lumen Store works without the internet too, from a USB stick that you fill on a computer:

1. Make a folder `lumen-store` on the stick. Put the list <https://api.lumen-os.net/store/v4/catalog.json> and its signature
   <https://api.lumen-os.net/store/v4/catalog.json.sig> into it, under the names `catalog.json` and `catalog.json.sig`.
2. Put the stick into the projector and open Lumen Store: at the top it says that the list comes from the stick.
3. Press Install on what you want. Its page names the `.apk` file that the stick does not have: the right one for your projector.
4. Look for this name in `catalog.json` on the computer. The address of the file stands there under `url`. Put the file into `lumen-store`
   beside the list, without a new name, and press the button again.

If a page says that a newer Lumen Core is needed, the Core comes first: open its page from there, get its file in the same way, install it and
restart the projector. Then install the add-on.

You can also choose the files before you go to the projector. Most entries have several builds, and one is right:

- `models` has the model code of your projector in small letters, for example `g0111`, or `*` for all. The codes are in the
  [table of projectors](../../README.md#supported-projectors). G0118 and G0148 stand in the list as `g0130`;
- `min_os` is not newer than your Lumen OS, whose version is at the top of the Store;
- of the builds that are left, the one with the highest `version_code`. An older one is not taken. If there are two with the same number, their
  `abis` differ, and the page in the Store names the one for your projector;
- `min_core` is the level of Lumen Core that the build needs. If yours is lower, take the file of Lumen Core for your model too: the entry with
  `"kind": "core"`, whose `core_api` is at least that number.

The page also says when the projector has not enough free space for a file. A list or a file that was changed is not
used, nor a list that is older than the last one your projector has seen. With the internet the Store shows the list of the server.

## Sleep and power-on

- Hold Power: the projector sleeps, the lamp goes off at once. The remote wakes it where you left it. "All
  settings > General > Short press of the power key" swaps the press and the hold.
- "All settings > General > Advanced settings > Power on and off > Sound at power-on": the sound of Lumen OS.
- Sleep timer: in the power menu (a press of Power) and in "All settings > General". The choices are 15 minutes to 2
  hours, or a time of your own.

## Updates

"Settings > Device preferences > About > Lumen OS update". A new version downloads by itself and installs
only after your OK. Your data stays.

## If something is wrong

- Blurry picture: the Focus key or "Focus > Autofocus now".
- Crooked picture: "Keystone > Auto keystone now", then "Restore screen to default" if needed.
- No HDMI sound on a soundbar: check "Sound > eARC" and "All settings > Input source > HDMI devices (CEC)".
- No HDMI picture after changing the mode: "Picture > HDMI mode > Compatible".
- Questions and bugs: the [4PDA thread](https://4pda.to/forum/index.php?showtopic=1121837) or
  [GitHub issues](https://github.com/Project-Lumen-OS/lumen-os/issues).
