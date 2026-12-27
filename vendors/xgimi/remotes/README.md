# Remote table

`remotes.tsv` lists every XGIMI remote and remote-like input device found in the stock dumps.
The columns are described in the file header. `./gradlew generateRemotes`
turns it into `apps/core/lumen-remote/src/org/lumen/remote/RemoteCatalog.java`; `./gradlew :image-plan:modelRules`
asks that every image has a Lumen key layout for each row with `lumen_kl=1`, and what its power buttons and its gear do.

"Remote buttons" (apps/core/lumen-remote README) reads three more tables here, also turned into Java by
the same task (`org/lumen/remote/keys/KeyTable.java`): `keys.tsv` (the shortcut keys of each remote, what stock does with them and
whether a user may give them an app or action), `fixed_keys.tsv` (keys never changed: arrows, OK, Home, Back, the
gear, the microphone, the focus key, power, volume) and `key_actions.tsv` (projector actions a key can do: the stock
custom-key functions Lumen has, each with its icon). Stock evidence: `xgimi_action_config.xml` (`custom_key_v2`),
XRMService `XrmDoAction` / `XrmShortcutEvent` (2116 screen saver key, 2117 Shortcut Key, 2118 to 2126 app keys) and
SystemUI_release_838 / 848 `RemoteCustomKeyUI`, `res/xk.json` (bindable keys 2320 to 2323) and `res/_i.json`
(functions) of G0111, G0155, H0062.

Key names (`keys.tsv` `name`) say what is printed on the key. App keys: the logo the stock opens for that key,
`XrmDoAction` by `persist.xgimi.rc.version` (the remote's own version): default (B992C) VIDEO0 Youku, VIDEO1 Tencent
Video, VIDEO2 iQIYI, VIDEO3 Mango TV, VIDEO4 bilibili, B992B VIDEO2 bilibili and VIDEO3 Mango TV, B995C VIDEO3
bilibili (`sys_quick_app_config.json` of every dump: the same five apps, no Netflix or YouTube key on any XGIMI
remote here). A test Z9X remote sends 230 (a Chinese "TV" logo) and 134 (bilibili), the default map. Function
keys: `services.jar` `XgimiWindowManager` names 2116 `remote_screen_saver_button` and 2117 `remote_diy_button`,
newsettings `bluetooth_rc_custom_key_text` "Shortcut Key", `bluetooth_rc_custom_key1_text` to `4` "Shortcut Keys
1" to "4" (SystemUI 848 `res/raw/shortcut_professional_remote_config.json`: remote B975D_CY03 keys 2320 to 2323,
B870C / B872C keys 2320 and 2321).

`focus_guide.tsv` picks the picture and the text of the focus page (menu.json hint `focus.guide`) by the firmware string of the
remote, as the stock does (newsettings `RemoteFocusCell`, `persist.xgimi.rc.version`). Lumen reads the string of the remote in use once over
Bluetooth (`RemoteFirmware` of lumen-remote) and the picture follows it (`FocusGuide`). Until then the hint of the model counts, which goes by
the remote that it comes with, `own_remotes.tsv` (from its stock getprop, held by `FocusGuideTest` of lumen-menu). Only the B990C remote has
the key on its side. A remote without a picture of ours has no row, for a wrong picture is worse than none.

## Evidence

- Names: the stock Bluetooth stack of the X50 / RS30 family (btservices APEX, `Bluetooth.apk`,
  `com.android.bluetooth.btservice.BluRemConService.isXgimiRc`: `String.contains` of `XGIMI RC`, `BLuetooth 4.0 RC`,
  `Aladdin RC`, `MOVIN RC`, `Dangbei`, the Chinese name), the RS30 bootwizard `PairRemoteReceiver` and
  `com.xgimi.bluetoothservice` (`XgimiRcInfo`: Battery Service and the OTA UUIDs).
- Stock remote name lists per family (`com.xgimi.bluetoothservice` string array `bluetooth_remote_control`, read with
  `aapt dump --values resources` from the stock `BluetoothService.apk`; `XgimiUtils.isRemoteControl` = exact equal):
  | family | stock dumps (apk sha256) | names |
  |---|---|---|
  | Z9X | G0082 6.15.62 (b5f4a581) | BLuetooth 4.0 RC, Aladdin RC, XGIMI RC, Dangbei |
  | HB | G0130 (ea8bb0c7), G0148 (235bc5bf) | same four |
  | X50, TITAN, RS30 | G0111 1.3.38 / H0063 1.3.38 (01566c4c), G0111 work / H0062 1.2.99 / G0170 1.2.5 (543dab10), G0155 / G0169 (02d197ff) | same four |
  | RS 20 | 1.6.55 XR03C, system partition of the FULL zip (c566efb1) | same four |
  | Play 6 | G0058 1.7.16 and 1.8.127 (5bb0b8e5) | BLuetooth 4.0 RC, Aladdin RC, XGIMI RC |

  No stock list has the names the remotes in use advertise: `Xgimi-RC-X50` (a tester's X50, 2026-11-29, HID 000d:3843),
  `Xgimi-RC-Z9XHB` (a tester's HB, HID 000d:3843), `Xgimi-RC-S3R` (000d:3843). Stock pairs them by the RcPair advert
  mark (manufacturer data 0x000D `38 38 02 00 00`) and maps their keys by the HID ids (`Vendor_000d_Product_3843.kl`,
  every family but Play 6). So the table keeps these names on the 000d:3843 row, RemoteMatch reads `-` and `_` as
  spaces (any `Xgimi-RC-<model>` is an `XGIMI RC`), and a bond whose input device has a `ble_remote` row's HID ids is
  the remote.
- Key layouts: `vendor/usr/keylayout/Vendor_*.kl` of G0082 (Z9X), G0111 (X50), G0130 / G0148 (HB family), G0155
  (RS30), H0062 (Titan) and G0058 (Play 6); `stock` lists the models that ship each file. G0118 (HB family) runs the
  G0148 V6.17.12 vendor build (its stock reports: the same vendor build.prop and config files), so it ships the G0148
  files and is listed with it.
- Voice: `vendor/etc/remote.txt` (HID audio report of the XGIMI remotes) on G0082, G0111, G0148 (same file), G0130
  (its own).
- Live: the X50 at a tester's (Lumen x50-1.0.10-beta4): `XGIMI RC` bonded, input device 000d:3840 with the Lumen
  `/system/product/usr/keylayout/Vendor_000d_Product_3840.kl`.

## IR (what a foreign remote's IR keys can and cannot do)

The IR receiver decodes in the vendor partition (`tvconfig/config/ir_config.ini`, `mufirkeymap`), which Lumen never
writes. Its Android key map (`[Android_TV]`, header 0x8877) is the same file on G0082, G0111 and G0155 and the same
map on Play 6 (`cusdata`), so the IR keys of any XGIMI remote (power, and every key while Bluetooth is not bonded)
reach Android as the same scancodes of `Vendor_3697_Product_0001.kl` on these models. The HB family dumps
(G0130 / G0148) carry no `ir_config.ini` in the extracted tree: not verified there. A remote with another IR header
(not 0x8877) would only work through Bluetooth.
