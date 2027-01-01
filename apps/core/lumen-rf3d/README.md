# lumen-rf3d: Bluetooth 3D glasses beside DLP-Link

The projectors show 3D for glasses that look for a flash in the picture (DLP-Link). Glasses of the Full HD 3D Glasses Initiative listen to Bluetooth instead (the Bluetooth 3D Synchronization
Profile, 3DSP). With this module both kinds work at one time, and any number of them: the flash stays in the picture, and falls into the time when the shutters of the Bluetooth glasses are
shut. Nothing is written into the DLP, and nothing into the flash of the Bluetooth chip.

| class | what |
|---|---|
| `Glasses` | what the rest of the app sees: what is wanted goes in, what the glasses have comes out |
| `GlassesEngine` | makes it for this projector |
| `Life` | the way there and back, on one slow thread: the program of the chip, the place, the broadcast, and a look every five seconds at whether all of it is still there |
| `Host`, `AndroidHost` | what the engine needs of the projector around it: init, Android's Bluetooth, the vsyncs, threads and time. A test makes one up (`World`) |
| `InitServices` | the name by which init can start the vendor's service again, read on the projector and never guessed |
| `Chip` | what a chip needs before it can broadcast. `mt7920` has the one for the MediaTek MT7920: `Mt7920` with the rules, `ChipProgram` with the words, `UsbPort` with the way to its memory |
| `Beat`, `Frames`, `Line` | the beat of the screen out of the vsyncs of Android |
| `Point` | keeps the vsyncs of Android those of the screen, also on a picture that stands still |
| `ChipClock` | the clock of the Bluetooth chip against the clock of Android |
| `Beacon` | the 17 bytes that say when which eye opens |
| `Broadcast` | asks the chip for its clock all the time and puts a new message into the broadcast four times a second |
| `Pipe` | one queue for the commands of Android and of the glasses. Android never hears of the commands of the glasses |
| `Display` | the role of the 3D display: who we are when glasses look for one, the kept address, the synchronization train, the broadcast |
| `Link`, `AidlLink` | our place between Android's Bluetooth and the vendor's service |

## What it does to a projector

1. **The chip.** Its firmware knows the commands of the broadcast and does nothing with them. A program of ours goes into its memory, only if the firmware is the one that the program was made for, and only when every
   word of it reads back is it switched on ([tools/mt7920](tools/mt7920/README.md)). The next start of the chip has the stock again. Until then the program stays, also when the glasses are off:
   nothing takes it out, and without our commands it does nothing.
2. **The place.** The engine registers itself under the name of the vendor's Bluetooth service and passes everything on. Android's Bluetooth starts anew once for that, and the remote is away for some
   seconds. The same happens when the place goes back. The broadcast itself starts and stops without it.
3. **The way back.** Whatever goes wrong, the vendor's service gets its place back. While the place is taken, the property `sys.lumen.rf3d` has the name of that service for init. If the app dies, its next start finds
   it there and starts the service anew, and Android's Bluetooth finds it again. The property is in memory only, and so is everything else here: a restart of the projector has the stock.

Bluetooth that the user has switched off stays off. One that he wants and that has gone by itself is Android's to start again. If it is not there after half a minute, the engine gives the place back and switches it on. If the
vendor's service, the chip or Android's Bluetooth fails more than three times in ten minutes, the place goes back too, and the engine says that it failed.

A sleep must not cut a restart of Bluetooth in two, for the remote could not end it then. So the engine begins nothing at a dark screen, and gives nothing back there while the remote works. It keeps the projector awake from the
program in the chip until Bluetooth is on again, and until the chip has ended a broadcast.

## Left and right

At 60 Hz a pair of pictures begins with each vsync of Android, so the sides are known: that is how the RS30 Pro Flagship runs in 3D. At 120 Hz each eye has a vsync of its own, and nothing in Android says which
one is the left one. Then a new broadcast begins its count at either of them, and the user can swap the eyes. But they never change sides by themselves: when the beat of the screen jumps, `Frames` goes on from
the last pair of the beat before. After more than ten seconds without a vsync, or a jump by about half a picture, nobody can know it any more. Then the log says that the eyes may have changed sides.

## The beat of a screen that stands still

Android asks the screen for its real vsyncs only while something is drawn. Else it counts on by itself, and its count is beside the screen by up to 200 us more with every second: a log that says `noise 0 us` and
another beat than 60.0000 or 120.0000 Hz shows it. Glasses that went with it lost their time within seconds, and the picture turned red and blue. So `Point` draws an empty layer of two by two pixels with every vsync
as long as the glasses are told. The layer comes from the one factory of Lumen's windows, and like them it leaves a video on its own plane.

## What is proven, and what nobody has tried

On a XGIMI RS30 Pro Flagship (MT7920, Android 14, 3D side by side at 120 Hz), with Full HD 3D glasses:

* The shutters alternate, and they follow our values: with longer pauses between the eyes the glasses get darker. The chip of the projector sends this itself.
* An earlier version of the program in the chip has broadcast for 17.5 hours without a refused command. The one that is here has not run for so long yet.
* Each eye sees its own picture, and a pair of DLP-Link glasses shows 3D at the same time. That was measured while the chip of another projector sent the signal, with `guardUs` 2000.
  Of the steps from -4000 to +4000 us the first one was the cleanest, and from -7000 to -5000 all were equally clean, so -5500 was taken. At +3200 us the picture got red: that is the flash of DLP-Link, which falls into open
  shutters there. Swapped eyes are half a pair away, at about +2800 us at 120 Hz, so a red tint is most likely a sign of them.

Not checked yet: a 3D picture with this shift from the chip of the RS30 itself, and so a whole film too; the picture with a `guardUs` of 1200 or 500, where the shutters stay open longer than in the measurement; many hours with this
version of the program; Bluetooth sound at the same time; the remote during the broadcast; sleep and wake. All of the above was seen with a trial that was started by hand. This engine, which takes the place as a part of the
projector app and writes the chip through Android's USB service, has run in its tests only.

The chip does not say whether any glasses listen, neither when they look for a display nor when they have found the broadcast. So the log cannot tell it either.

## Another chip

It needs the commands of the Connectionless Peripheral Broadcast: a chip that answers HCI 0x0c74 with 0 has them, and its `Chip` has nothing to load. 0x1f or 0x01 says that it has not. What the MT7920 takes is made for one
version of its firmware, word by word, and fits no other chip and no other version.
