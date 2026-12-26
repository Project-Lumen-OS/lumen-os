# LumenDsuInstall

"Install Lumen OS on this projector" while Lumen OS runs as a DSU try on the stock system: writes it into the
inactive A/B slot without a computer, keeps the stock slot as the fallback. Design, flow, per-model data, proven vs
unproven and the first HB test: [DESIGN.md](DESIGN.md).
Which stock version of which model may be installed on is said by the table `[release]` in `devices/<code>/model.toml` and by
nothing else: `live` installs after the checks pass, `dry` allows the trial and the checks only, `refuse` says why not. A
version without a line is refused. `./gradlew :image-plan:modelTables -PmodelTablesWrite=true` makes `InstallModels.java` of it, and
the catalog of Lumen OS Live is made of the same lines.

- Build: `./gradlew app -Papp=LumenDsuInstall` (app + root engine).
- Tests: `./gradlew :live-installer:check`. Whole installs on made-up projectors, each guard before a write, the readers of the formats of
  a stock system, and the keys and the lock of the screens until the install ends (DESIGN.md 2b). They want `python3` and `mke2fs`.
- Whether these tests see a guard that is gone: `./gradlew :live-installer:pitCheck`. A new mutant that survives needs a test, or its
  proof in `test/pit-equivalents.tsv`.
- What the programs of an image and erofs-utils say about what the installer writes: `./gradlew suite-live-installer`. The root wrapper:
  `./gradlew suite-live-installer-wrapper`.
- Files of real projectors are never in the tree. Who has them runs `RealStockTest`, which names the variable for each.
- The check details on screen are plain words (`CheckText`, `res/values*/strings_details.xml`). The app speaks all 17
  languages, from right to left where the language does: `./gradlew :live-installer:check` reads its texts and draws its
  screens in each of them. The
  engine's technical lines stay in `/data/lumen_dsu/report.txt`, `log.txt` and the copy for help in
  `/sdcard/Android/data/org.lumen.dsuinstall/files/` (adb pull).
- Root side by hand (adb root): `CLASSPATH=<apk> app_process /system/bin org.lumen.dsuinstall.RootMain probe|check`.
- Image integration: [image/INTEGRATION.md](image/INTEGRATION.md).
