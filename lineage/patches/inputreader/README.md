# Input reader patches (every LineageOS 21 base)

`0001-layout-mapped-button-range-keys.patch`: frameworks/native (pinned revision bb156c09 in
`lineage/manifests/lumen-lineage-21.xml`), `services/inputflinger/reader/mapper/KeyboardInputMapper.cpp`.
AOSP 14's `isSupportedScanCode` drops the scan codes 0x110..0x11f (BTN_MOUSE..BTN_JOYSTICK - 1) before the key
layout is read. The XGIMI projectors' RS-232 "simulate key press" command (instruction 07) makes the vendor libxgimi
write EV_KEY 260 + its parameter into the keypad node "MTK TV KEYPAD" (3697:0002): Power, Source and the Up, Down and
Right keys land below 272 and work, Left, OK, Back, Settings, Home, volume up and down, focus and mute land on 272..281
and were dropped, although `vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl` maps them. The stock
libinputreader has no such filter. The mapper now also takes a code of that range when the device has no pointer (none
of the CURSOR, TOUCH, TOUCH_MT, TOUCHPAD classes) and its key layout maps it to a key. Mice, touch screens and
touchpads keep the AOSP filter; a device whose layout maps no code of the range sees no change; codes outside the
range are untouched.

Wired into every base: `lineage/bases/arm64` (Z9X, X50, TITAN, RS 20, KD11CN), `devices/g0155` (RS30 lines, MIRA,
AURA), `devices/g0058` (Play 6, HB). The guard `tools/kt/kt base-origin check` (ButtonRange) is red when a key layout
an image can carry maps a code of the range and a base a model builds on lacks this set.

Checks:
- `sh lineage/patches/inputreader/check.sh`: the patch applies to the pinned source exactly (no fuzz), fetched
  read-only from GitHub; `LINEAGE=TREE` takes the files of a synced tree instead.
- AOSP's own host gtests that the patch adds to `services/inputflinger/tests/InputReader_test.cpp`
  (`KeyboardInputMapperTest.Process_LayoutMappedButtonRangeOnDeviceWithoutPointer`, `Process_KeypadDpadInButtonRange`,
  `Process_UnmappedButtonRangeIsDropped`, `Process_MappedDigitizerRangeStaysDropped`, and
  `KeyboardInputMapperPointerTest` for each pointer class): `m inputflinger_tests` in the base build's out folder,
  then `out/host/linux-x86/nativetest64/inputflinger_tests/inputflinger_tests --gtest_filter='KeyboardInputMapper*'`.
  The pinned tree's `InputDispatcher_test.cpp` does not compile (an override of a policy call frameworks/native no
  longer has): leave that one source out of the module for the run.
- `SerialKeysTest` of the LumenProjector host suite (`apps/LumenProjector/host/activity/test/run.sh`): every key
  parameter of the stock RS-232 command set lands on its key in the keypad layout, the family's base builds this set,
  and the patch keeps its shape.
