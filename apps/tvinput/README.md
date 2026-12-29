# apps/tvinput: the HDMI input app of every model

`org.lumen.tvinput`: the TV input service of the HDMI ports, the HDMI viewer (`PassthroughActivity`), the source at
power-on, HDMI-CEC switches and the plug tip. One source for every model; a model differs only by data.

## The package

One APK for every model, put together by `app.layers` ([README-apps.md](../../image-plan/README-apps.md)); its number is the
`version` line there. The APK name and the package are fixed: units update the same file in place.

## The child lock

Every way to an HDMI input ends in this app: the Source key, the lists, a cable, One Touch Play, the source at power-on, an app with the address of the
input. So the child lock is asked here last (`HdmiDoor`, [lumen-parental](../core/lumen-parental/README.md)):

- the viewer tunes nothing, shows nothing and takes no sound before the lock lets the input in. Without a lock that is known at once, also in the first
  seconds of a start. Else Lumen Home answers: the viewer opens, or it closes behind the password screen, which opens it again. An input that is on screen
  stays while another one is asked for.
- a session of another app's `TvView` takes no hardware before (`HdmiSession`), so it has no picture and no sound, the vendor's source stays, and no
  console is called.
- let in is let in for that viewer: it goes on after the sleep of the projector, and back from under another screen Home still knows it. It ends with the home
  screen, with another input and with the viewer.

## The ports

`HdmiInputService` gives every HDMI port one input. The number in its id is that of the device in the vendor's input service: the port's own with XGIMI,
5 and 6 with JMGO, whose service (that of MediaTek) lists every source a second time for a second window. Those get no input, as in the stock. Whoever
wants the port of an input asks for it (`HdmiInputs.portOf` here, `HdmiPorts.portOf` elsewhere).

## What an image may say

`ro.lumen.tvinput.back_hint=true`: the one-time "BACK controls the device, HOME leaves" hint (stock xhplayer shows it only
where `ro.vendor.xgimi.system.isatv` is true). The property files of the Z9X HB line set it; without
the property there is no hint. A new model needs no code and no recipe here.

## Tests

- `./gradlew :tvinput:check`: tests of the boot source, BACK key, exit select, plug switch and tip,
  HDMI focus, port rule and route, and of the child lock at the viewer and at a session (`ViewerDoorTest`, `SessionDoorTest`).
- `./gradlew app -Papp=LumenTvInput`: the package.
