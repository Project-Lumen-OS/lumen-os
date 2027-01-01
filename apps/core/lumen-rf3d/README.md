# lumen-rf3d: Bluetooth 3D glasses beside DLP-Link

The projectors show 3D for glasses that look for a flash in the picture (DLP-Link). Glasses of the Full HD 3D Glasses Initiative listen to Bluetooth instead (the Bluetooth 3D Synchronization
Profile, 3DSP). With this module both kinds work at one time, and any number of them: the flash stays in the picture, and falls into the time when the shutters of the Bluetooth glasses are
shut. Nothing is written into the DLP, and nothing into the flash of the Bluetooth chip.

| class | what |
|---|---|
| `Glasses` | what the rest of the app sees: what is wanted goes in, what the glasses have comes out |
| `GlassesEngine` | goes there: the place, the program of the chip, the clocks, the broadcast, and the way back |
| `Host` | what the engine needs of the projector around it. A test makes one up |
| `Chip`, `mt7920.Port` | what a chip needs before it can broadcast, and its words over USB |
| `Beat`, `Frames`, `Line` | the beat of the screen out of the vsyncs of Android |
| `ChipClock` | the clock of the Bluetooth chip against the clock of Android |
| `Beacon` | the 17 bytes that say when which eye opens |
| `Pipe` | one queue for the commands of Android and of the glasses. Android never hears of the commands of the glasses |
| `Display` | the role of the 3D display: who we are when glasses look for one, the kept address, the synchronization train, the broadcast |
| `Link`, `AidlLink` | our place between Android's Bluetooth and the vendor's service |
