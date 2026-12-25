# LumenDsuInstall

"Install Lumen OS on this projector" while Lumen OS runs as a DSU try on the stock system: writes it into the
inactive A/B slot without a computer, keeps the stock slot as the fallback. Design, flow, per-model data, proven vs
unproven and the first HB test: [DESIGN.md](DESIGN.md).
Which stock version of which model may be installed on is said by the table `[release]` in `devices/<code>/model.toml` and by
nothing else: `live` installs after the checks pass, `dry` allows the trial and the checks only, `refuse` says why not. A
version without a line is refused. `./gradlew :image-plan:modelTables -PmodelTablesWrite=true` makes `InstallModels.java` of it, and
the catalog of Lumen OS Live is made of the same lines.

- Build: `./gradlew app -Papp=LumenDsuInstall` (app + root engine).
- Tests of the rules (which version, which image): `./gradlew :live-installer:check`.
- Installs on made-up partitions: `sh apps/live-installer/test/run.sh` (with `LF_REAL_SUPER_HEADS="hb:... x50:..."` for the real stock heads).
- The lock of the final install (no leaving or closing it with the remote until it ends, DESIGN.md 2b): quick suite
  `sh apps/live-installer/test/lock_tests.sh` (+ `wrapper_tests.sh`), mutants `python3 apps/live-installer/test/lock_mutate.py`.
- The check details on screen are plain words in English and Russian (`CheckText`, `res/values*/strings_details.xml`).
  One language per screen: a language folder carries every text of the app or is deleted, so another system language
  reads English everywhere (`test/strings_check.py`). The
  engine's technical lines stay in `/data/lumen_dsu/report.txt`, `log.txt` and the copy for help in
  `/sdcard/Android/data/org.lumen.dsuinstall/files/` (adb pull). Quick suite `sh apps/live-installer/test/details_tests.sh`.
- Root side by hand (adb root): `CLASSPATH=<apk> app_process /system/bin org.lumen.dsuinstall.RootMain probe|check`.
- Image integration: [image/INTEGRATION.md](image/INTEGRATION.md).
