# DSU patches (gated; not built into an image yet)

`0001-libfiemap-loop-fallback-for-dsu.patch`: lets Lumen OS's own gsid install a DSU on XGIMI projectors, whose
/data is not on device-mapper. Without it `gsi_tool install` fails on Lumen OS with "Cannot map image: /data must
be mounted on top of device-mapper." (seen on a Z9X, 2026-11-08); XGIMI's stock gsid works because it still has
this fallback.

- Scope: only images under `/data/gsi/dsu/`, only with `ro.lumen.fiemap.loop_fallback=1` in the image. OTA
  snapshot images and first-stage init are unchanged; without the property the binary behaves exactly as today.
- Offline check: `sh lineage/patches/dsu/check.sh <pinned image_manager.cpp>` (sha256 of the pinned file in the
  patch header; the file comes from LineageOS/android_system_core ec299bf6).
- Build: put `dsu` into the list `every` of `lineage/bases/sets.toml` and build the module: `./gradlew buildBase -Pbase=arm64
  -PbaseTargets=gsid`; the image takes `/system/bin/gsid` from that build plus the property.
- Use: a DSU try started FROM Lumen OS. A DSU started from stock does not need it (the stock gsid maps with loop
  devices, and inside the DSU /data is `userdata_gsi`, a device-mapper device).
