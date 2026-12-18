# Sound info (org.lumen.module.soundinfo)

## 1.0 (versionCode 1)
- A Sound row (off by default) shows a card over the film Kodi plays: the format (Dolby TrueHD, Atmos, Dolby Digital
  Plus with objects, Dolby Digital, DTS, DTS-HD MA, PCM), the channels or the Atmos bed, the room seen from behind the
  seat with the objects as dots (sized by their gain, a trail while they move, the 7.1.4 speakers for scale) and a bar
  per channel. Read from the film's own sound track about ten seconds ahead, without decoding it: TrueHD access units
  and their Evolution frame, E-AC-3 frames and their EMDF, the object metadata (OAMD) in both; PCM levels are measured
  from the samples, Atmos gains come from the mix data and the card says so. DTS:X objects are not read.
- Local MKV files only (this device, USB): Kodi tells the file and the playhead (Kodi: allow remote control from
  applications on this system); other apps and the HDMI inputs give no sound data a module can read.
- Drawn by Lumen Core's overlay host (Core API level 9, capability overlay): Core hides the card while a menu is open
  and limits its size and rate. A second row opens the module's screen: file access and the Kodi setting.
- Ported parsers keep their licences: the truehd crate 0.7.3 (Apache-2.0) and Skrin (MIT: Room, Window, Eac3, and
  parts of Emdf and TrueHd), see assets/licenses/NOTICE.
