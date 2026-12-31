# lumen-menu: the projector menu

The menu of every Lumen projector: the quick menu that the gear key opens, All settings behind it, the power menu, the light bar
and the small strip of a picture setting. No class here knows a model. What a model has stands in its `menu.json`
([docs/ADD_A_MODEL.md](../../../docs/ADD_A_MODEL.md)), and what its hardware does is behind one interface, `ProjectorFeatures`.

`org.lumen.menu` is plain Java: values, rules and what the menu consists of. `org.lumen.projector.panel` is the Android side: pages and
drawing. The windows that they stand in and the rows that they are made of are [lumen-panel](../lumen-panel/README.md).

## One change, from the key to the hardware

    a row, a tile, a remote key, Lumen Core, the network API
      -> FeatureStore.set        may it be changed now, is there a question first
      -> ProjectorFeatures.set   the adapter of the family makes the vendor call
         or ValueSource.set      the app keeps this feature itself
      -> FeatureStore reads again and tells its listeners
      -> MenuController shows the new MenuState on the rows and tiles

After a change a row shows what was read, not what was pressed: a write that the vendor refuses leaves the old value on it. That it took
the command (`Answer.done`) and that it has the value (`Answer.now`) are two things.

What is known of a value is one of four answers, `Known`, from the adapter to the last consumer: read, not read yet (the dots on a row), not
said by the projector (the dash), not there (no row). No likely value stands for one of the last three. [docs/STATE.md](../../../docs/STATE.md) names
the owner of every value, who reads and writes it, and how a write is confirmed.

The answers come later, and in between the user presses again, the input changes or the vendor's service dies. `FeatureStore` puts them in
order: a read that a change has overtaken is done again, a projector that has gone has no values, and who asks for true values
(`FeatureStore.fresh`) hears yes only when they were read after the question. Whoever learns of a change that no row wrote says so with
`stale()` (whoever shows the values reads again) or `outdated()` (the next one who needs them does). An adapter has one duty in this: its
answers come in the order in which the device was read. A page that reads something itself takes `Newest` of `lumen-ui`.

## Where is what

| question | class |
|---|---|
| Which features are there, and what holds for a feature on every model? | `FeatureId`: one line each, with the kind, the name, the icon, the line under it, the `Trait`s and the list of its options, which `Choices` has with their words |
| What does this model have? | `MenuProfile`, its `menu.json` read strictly: with a mistake in it the menu stays empty. `GameProfile` is its game menu |
| Which page, group and tile has a feature? | `MenuSpec`: the tables at its top for every model, and the menu of this one made from them and the profile. `Section` has the name and the icon of a page |
| Who holds the values? | `FeatureStore`, one per process, `now()` is a `MenuState`. `AppStore` makes it on Android |
| Who talks to the hardware? | the `ProjectorFeatures` of the family, in `vendors/<maker>/hal/<interface>`. Nothing in this module makes a vendor call |
| Who keeps a feature that is no vendor call? | a `ValueSource`: `ModuleScreens` (settings of Android and of the shared modules, one line of its table each), `CustomPictures`, `InputPictures`, `HomeRows`, and what a part of the app adds with `AppStore.add` |
| Who refuses, asks or hides? | the family, with the rules of the stock that are the same everywhere: `PictureSettingsRule`, `SignalRule`, `IrisRule` |
| What becomes of a change that the user makes? | `MenuChanges`: the refusal or the question before it, the write, and what he is told |
| Who builds the pages? | `MenuPages` from the `MenuSpec`, `OwnPages` for those with rows of their own (inputs, HDMI, Bluetooth, sound output, sleep timer) |
| Who makes a row and gives it its value? | `RowBinder`. `RowForm` says what kind of row it is, `RowLook` what it shows, `ValueText` has the words |
| Who decides what a key does? | `MenuWindow` while the menu is open. `GearPress`, `PowerPress`, `LightKeys`, `KeyEntry` and `ProKeyRule` are the rules of single keys |
| Who opens the menu from outside? | `MenuRequest` names the places, `MenuController.show` opens one, `KeyPlaces` has the buttons of the remote |
| Who draws? | `MenuView` with `QuickCardView`, `PopupCard` and `AllSettingsView`; `MenuRowFrame` one row, `CardTile` one tile. `MenuLayout` has the measures, `MenuStyle` the colours |
| Which window is it in? | a `PanelHost`: overlay windows (`OverlayPanelHost`), or the one activity of an app that adds none |

`MenuController` ties these together and is what the app calls. Without a screen the same store answers through `MenuRemote`, for
Lumen Core and the network API.

## What the user arranges

- The quick menu: `QuickCard` shows it, `QuickEditMode` and `QuickEditSheet` are the editor behind the pencil. The rules are in
  `org.lumen.menu.quick`: `QuickCatalog` (what can be put in), `QuickOften` (what the list begins with), `Presentations` (which looks a kind of item
  has, only the gear and the pencil are circles), `QuickEditor` (one step), `QuickPacker` (how it is laid out),
  `QuickLayoutJson` (how it is stored, and repaired when a row is gone). It is written only when the user has changed something.
- All settings: `AllSettingsOrder` with `FullLayout`, the editor is `FullEditPages`.
- "Picture on every input": `InputCopy` decides what goes to which input, `PicturePass` reads and writes it one call after the
  other, `CopiedPictures` is what is remembered. A pass belongs to one picture on one input and ends when another one is on screen.
  Nothing is written to the projector before the disk has said that it has the values from before (`InputCopy.keep`), so Undo knows them after a
  power cut at any moment. A disk that refuses lets the copy not begin.

## Whatever can be a tile

The card and the editor know one interface, `QuickSource`. `QuickSources` has the list:

| source | its tiles | OK |
|---|---|---|
| `SectionTiles` | All settings, the pencil, the sections of the card, the whole Picture page | opens it |
| `SettingTiles` | every setting of the menu, from `MenuItems` | what its row does. A setting with a tile on the card of the model does what that tile always did |
| `InputTiles` | `input:<port>`, each HDMI input | what choosing it in the list of the inputs does |
| `AppTiles` | `app:<package>`, each installed app that can be opened, without the `HelperApps` of lumen-system | opens it, the child lock is asked first |
| `AddOnTiles` | the rows of Store modules | Core does it |

A source says which items it has (id, kind, group, the words that the search finds it by), the name and the icon of each, what the tile says now (`Face`: the value, on or off,
whether it can be used), what OK does, and if there is more, what a held OK and the arrow behind the last tile do. A held OK that a source does not take opens the editor with that tile. One that it does take opens a list,
and `MenuPages` puts "Move or remove tile" behind it.

A new source is one class and one line in `QuickSources`. What it has to keep:

1. An id is in the menus that users have stored, so it stays the same for ever. An id that no source has now stays stored in its place and is not shown.
2. Everything is asked on the main thread, also while the focus moves. A source that needs Android or another app reads on a thread of its own when `look` says so, answers with what it knew
   last until then, and tells `Card` what has changed. Nobody pays for a source whose tiles he does not have: `look` names the tiles of his menu, and only the list of the editor asks for `every` one.
3. `watch` says when the card is on screen. Nothing follows anything without it.
4. `settled` runs what it is given once the answer has come. The Lumen Store asks: the place of an app that is not read yet looks free.
5. A source that fails costs its own tiles and no others: `QuickSources` catches what any call throws, and what the source could not say is empty.

## Rows of Store modules

A module names a page and the rows it wants to stand beside. `Beside` finds the place, `GuestRows` puts the rows there and lets them
go with the menu, and `AddOnRows` has them for the quick menu (`AddOnTiles`) and the remote keys.

## What is stored

| where | what |
|---|---|
| `Settings.Secure` `lumen_quick_menu`, `lumen_full_menu` | the user's order, per Android user |
| `Settings.System` `customize_data_key` | the names of the user's picture modes, as the stock keeps them |
| preferences `lumen_panel` | the last tile, the last eye protection mode |
| preferences `lumen_menu_look`, `lumen_gear_key`, `lumen_power_key` | side and size of the menu and what LEFT and RIGHT do on a value, the short press of the two keys |
| preferences `lumen_input_pictures` | the copies between the inputs, and what each input had before |

Users have these: a name stays as it is. A feature that got another id is in `FormerIds`, so a stored menu and a client of the API
still find it.

## A new row

1. One line in `FeatureId`: the id, the kind, the name, its icon as a tile, and for a choice its list in `Choices` (an option and its words). Its place in the
   tables of `MenuSpec`. Its texts in all 18 languages under `res`. The rows, the tiles, the editor, the voice and Lumen Core take everything from there.
2. `off` in `devices/_menu/base.menu.json` says why a projector does not have it, and `features` in the menu of each family that has it takes it back ([the menu](../../../devices/README.md#the-menu)). `./gradlew :image-plan:modelRules` names a
   model about which nothing is said.
3. Each adapter whose models have it reads it into the `MenuState` and writes it in `set`. [vendors/xgimi/hal](../../../vendors/xgimi/hal/README.md#a-new-call-to-the-vendor) has the way of a new vendor call. A feature that is the same without
   one everywhere goes into a `ValueSource`: a setting of Android or of the app is one line in `ModuleScreens`.
4. `./gradlew :lumen-menu:check` writes each menu that has changed as text. Compare, and copy what you meant: `cp -R build/gradle/lumen-menu/recorded/. apps/core/lumen-menu/test/snapshots/`.
5. The checks of the adapters. `LiveMenu` presses every option of every model over a made-up vendor. `dead rows and options` names what is not answered: the adapter, or the vendor of the test, which has to keep the new value
   (`keepsAll` in `HidlFamily`, `VendorDoors` of the MT9681).
6. A file in [changes](../../../changes/README.md) with its note for the users.

## A new icon

`res/drawable/lumen_qpd_ic_*.xml` are animated vectors on a grid of 24 x 24. What stands in the vector is the look at rest. `CardTile` starts the animation when the focus comes
and puts it back when the focus goes. The head of each file says what moves, and names Lucide where the path is from there.

* Lines are white, 2.1 wide, with round ends. A filled part behind them has 0.18.
* A line that draws itself moves `trimPathEnd` from 0 to 1. What turns or grows stands in a group with its middle as the pivot.
* What begins later first jumps to its start value with a duration of 0, otherwise it would show its rest until then.
* `lumen_qpd_spring` and `lumen_qpd_ease` are the curves of the theme.
