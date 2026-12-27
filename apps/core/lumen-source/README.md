# lumen-source

The Source key of every Lumen projector, built once: it switches the source and
only shows that it did.

- `SourceKey.onKey(context, event)`: the key receivers call it for `KEYCODE_TV_INPUT`; it acts on the first DOWN
  (stock: `pressBehaver 0`, no long press action). `SourceKey.press(context, why)`: the same step for the Source
  request receivers. The quick menu's Input tile opens the menu's input picker instead (lumen-menu SourcePage, the
  stock Input source list), which opens the picked port with `SourceKey.openPort`.
- `SourceCycle` (pure): the stock `XrmShortcutEvent.jumpToHdmi` rules. `SourcePress` (pure): a press while the card is
  up goes on from the last step. `OsdText` (pure): "HDMI 1 · PlayStation 5".
- `SourceInputs`: our HDMI inputs from the TV input framework (org.lumen.tvinput), their state, the CEC name, and
  which port is on screen (org.lumen.tvinput's `hdmi_state` provider).
- `SourceOsd`: the card, one overlay window, Lumen 2.0 palette (follows the theme), Inter. A new press while it is up
  changes the text in place and restarts the timer: no new slide, no blink.
- `SourceKey.openPort` / `SourceKey.goHome`: the one way every part of the projector app opens an input (the input picker, the
  page HDMI, RS-232, the network), and `SourceKey.openInput` for a CEC device with an input of its own (the page HDMI-CEC).
- The child lock is asked before (lumen-parental). Without a say of the lock the input opens here and now. Else a thread asks Lumen
  Home, and `Opened` says what became of it: `DONE`, `ASKED` (the projector asks for the password), `UNKNOWN` or `FAILED`. The card
  of the Source key names no input that is not open: the viewer's banner does it after the password.

Data `devices/<c>/source.tsv`: `after_last` (`home` or `first`), `osd_ms`. Tests: `./gradlew :lumen-source:check`.
