# ClipGuard for Lumen OS (Store module)

- 1.0: first version. ClipGuard by FenceMan: his DBLE model of the TITAN Noir Max ported to the
  projector's own DBLE (DBLE off when highlights appear, or DBLE only in dark scenes); off by default; MT9681
  projectors (X50 Ultra, Ultra Max, TITAN, RS30, MIRA, AURA), whose Lumen Core gives the frame capture and DBLE.
- 1.1: opens a Lumen Core session with a token of its process, so Core gives DBLE back the
  moment the module stops or dies (Core API level 2 kill switch); the frame level now comes from Core's one shared
  capture, so it also works while Turn off light on black frames runs. Works on a level 1 Core as before.
  Two new options from FenceMan's HTPC (AVS Forum), both off by default: DBLE off in bright scenes (from a level you
  set, 205 by default, on the brightest spots or the average brightness, with hysteresis), and DBLE off right after a
  cut to a bright scene for a number of frames you set (10 by default). The projector sees a cut once it is on screen
  (looking ahead would add input lag), so DBLE goes off a frame or two after the cut. Needs a level 2 Core (per-frame
  statistics); on an older Core these two options do nothing.
- 1.2: FenceMan's current numbers (ClipGuard Media Player 1.14.0): DBLE comes back 32 frames after
  a cut (1.3 s at 24p, the time DBLE itself takes to bring the laser up; settable 0 to 72), a scene is dark below 120
  on the level of the brightest 0.05 % (settable 5 to 250 in steps of 5; was 64), the bright scene gate starts at 120
  and the hold after a cut lasts 32 frames by default. The help says plainly that the projector switches at the cut
  itself (no look-ahead), so the first moments of a bright shot can still clip; each switch logs what the vendor's DBLE
  call took. Both options stay off by default.
- 1.3: ClipGuard follows your projector's DBLE strength: on Low it uses FenceMan's Low
  measurements (DBLE keeps the laser higher and climbs slower), on High the High ones; on a projector without a DBLE
  strength choice it uses the strength the projector is built with. It counts a tiny pure white light the way DBLE
  does (FenceMan's measurement), so it no longer turns DBLE off where such a light keeps the laser up anyway. "DBLE
  back on after" counts frames of the video that is playing: 32 frames of a 24p film keep DBLE off for 1.3 s, not the
  0.5 s of the 60 Hz menu. It reacts to every frame the projector captures instead of checking 60 times a second, so
  it uses less of the projector's processor. When Dynamic laser runs, it holds DBLE and ClipGuard waits instead of
  fighting over it. The settings screen scrolls, so the lower options and the help are reachable. The help says
  plainly what ClipGuard does: it turns DBLE off and on by FenceMan's rules and does not change the picture. The white
  light, the DBLE strength and the per-frame timing need a newer Lumen OS; on an older one it works as 1.2.
- 1.4: one switch to start. Turn on ClipGuard runs FenceMan's highlight rule with his
  values; the screen says right under it that ClipGuard needs DBLE on and waits while Dynamic laser runs (with DBLE
  off it has nothing to switch, which is why it looked like it did nothing). The rule choice, the values and the two
  scene rules moved under Rules and values, hidden until you open them. Turning the switch off stops everything,
  the scene rules too; your rule choice and values stay for the next time.
- 1.5: the row stands beside the projector's own DBLE rows in the professional settings (with a
  Lumen OS whose Lumen Core reads module places; an older one keeps it at the end of the Picture page).
