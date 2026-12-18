# LumenDsuInstall

"Install Lumen OS on this projector" while Lumen OS runs as a DSU try on the stock system: writes it into the
inactive A/B slot without a computer, keeps the stock slot as the fallback. Design, flow, per-model data, proven vs
unproven and the first HB test: [DESIGN.md](DESIGN.md). Live writes on their own only on the Z9X HB G0130 on stock
6.16.24 (the HB model codes G0130 / G0118 / G0148 x stock versions are a table, `Revisions.java`, DESIGN.md 4.2); the
X50 Ultra (G0111) writes on stock 1.2.64 since 2026-11-13, the Ultra Max (G0100) stays trial only until a real
Ultra Max dump is checked (`Revisions.G0100_LIVE`; 1.2.54 check and dry run only, DESIGN.md 4.1,
the design notes).

- Build: `sh apps/live-installer/build.sh` -> `build/LumenDsuInstall.apk` (app + root engine).
- Tests: `sh apps/live-installer/test/run.sh` (with `LF_REAL_SUPER_HEADS="hb:... x50:..."` for the real stock heads).
- The lock of the final install (no leaving or closing it with the remote until it ends, DESIGN.md 2b): quick suite
  `sh apps/live-installer/test/lock_tests.sh` (+ `wrapper_tests.sh`), mutants `python3 apps/live-installer/test/lock_mutate.py`.
- The check details on screen are plain words in English and Russian (`CheckText`, `res/values*/strings_details.xml`).
  One language per screen: a language folder carries every text of the app or is deleted, so another system language
  reads English everywhere (`test/strings_check.py`). The
  engine's technical lines stay in `/data/lumen_dsu/report.txt`, `log.txt` and the copy for help in
  `/sdcard/Android/data/org.lumen.dsuinstall/files/` (adb pull). Quick suite `sh apps/live-installer/test/details_tests.sh`,
  mutants `python3 apps/live-installer/test/details_mutate.py`.
- Root side by hand (adb root): `CLASSPATH=<apk> app_process /system/bin org.lumen.dsuinstall.RootMain probe|check`.
- Image integration: [image/INTEGRATION.md](image/INTEGRATION.md).
