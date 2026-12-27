# lumen-panel: windows, pages and rows

What the projector app and its modules show over the picture stands on this module. It knows no feature, no vendor and no other module but the look
(`lumen-ui`, `lumen-icons`): the menu, the game menu, the HDMI-CEC page, the pairing of the remote, the voice and the adapters use it, never the other way.

| question | class |
|---|---|
| In which window is it? | a `PanelHost`: overlay windows (`OverlayPanelHost` over `OverlayHost`), or the one activity of an app that adds none (part `activity-host`) |
| What is a window? | a `Panel`. `PageCard` shows the rows of one `Page`, `DialogPanel` asks one question; the menu is a window of its own (lumen-menu). `Stay` is the one table of how long each stays without a key |
| What stands on a page? | a `Row`: `ToggleRow`, `ChoiceRow`, `SliderRow`, `NavRow`, `CheckRow`, `TextRow`, `HeaderRow`, `EqBandsRow`. A row that was not read shows the dots, one that the projector did not say a dash |
| Who owns the remote while a motor is set by hand? | a tool, `ToolWindow` or `ToolActivity`. `KeyTools` sends the panel aside for it |
| Do the keys belong to a window of the app now? | `KeyFocus`: the cards for developers take none then |
| How does BACK on a screen of Android lead to the page it came from? | `ScreenReturnActivity` |
| A short notice over anything? | `Notify` |
| The main thread of the app? | `Ui.main()`, a `SafeHandler`: an error in one message does not end the process |
| Something is taken that has to come back, and the app may die before that? | `Marks`: the mark is on the disk first, or nothing is taken; it goes after the way back |

Tests: `./gradlew :lumen-panel:check` has the plain rules. The windows with a menu in them are asked in `:lumen-menu:robolectricTest` (`WindowHostsTest`).
