# RS30 Ultra Max (g0155) base image

The RS30 Ultra Max has a 32-bit userspace on an arm64 kernel with `CONFIG_USERFAULTFD=y`, so its image cannot start
from the arm64 Z9X 1.0.9 image the X50 uses, and the Play 6 / HB arm32 base (built without uffd GC) would make
odrefresh compile the boot classpath before zygote on this kernel. Its base is its own build:

- LineageOS 21 `lineage_gsi_tv_arm` from `lineage/manifests/lumen-lineage-21.xml` (Lumen's pinned manifest)
- the patch sets `kernel-compat sf tvinput input bt-sbc48k bt settings` (as the Play 6 base), `codec2`, `hdmi` and
  `inputreader` of `lineage/patches` (`hdmi`: the HDMI framework patches built in, no services.jar swap in the images;
  `inputreader`: a keypad's keys in the BTN_MOUSE scan code range reach its key layout)
- `OVERRIDE_ENABLE_UFFD_GC=true`, dexpreopt of the boot image and system server only
- `m systemimage apksigner`, AOSP test keys (the Mac moves the platform set to the g0155 key: SIGN_ON_MAC)

The build is data, the `[base]` table of `devices/g0155/model.toml`, run by the one base script of every model:
`build-logic/base/base.sh sync` (the pinned tree into `LINEAGE`), then `build-logic/base/base.sh build g0155` (the
patches laid over the read-only tree by `build-logic/base/overlay.sh`, the build in the `lineage-builder` container,
a failed step retried at most once more, memory guard; `base.sh plan g0155` prints it all without running). The
output is `<BASE_OUT>/target/product/generic/system.img`, pinned by sha256 in `base.sha256` together with its source
key (`source devices/g0155 KEY`, `tools/kt/kt base-origin`, docs/architecture/BASE_FROM_SOURCE.md): no image of this
family starts from a base built elsewhere or from a file kept without its key.

The build of 2026-12-07 on build-host (`eng.root.20261207.224753`, sha256 `f997481a...7c844`, key `49069f91...1664`,
from the one LineageOS tree `~/lumen-base/arm64-src`, out `~/lumen-base/g0155-out`, image `~/lumen-base/g0155/system.img`):
abilist `armeabi-v7a,armeabi` only, `ro.dalvik.vm.enable_uffd_gc=true`, boot.oat `concurrent-copying=false`. The recipe
(steps.tsv) refuses a base that fails any of them, and the stock kernel of the dump must have `CONFIG_USERFAULTFD=y` and
`CONFIG_COMPAT=y`. The pin since: the build of 2026-12-17 on build-host with the `inputreader`
set (`eng.root.20261217.144017`, sha256 `5594d640...254de`, key `f2de43e7...17c7`, out `~/lumen-base/arm-system`, image
`~/lumen-base/g0155-f2de43e76437/system.img`). Parity against the published rs30-1.0.10-beta18 (base 7d92ee57 of 2026-11-12):
`docs/architecture/base-parity/rs30.md`.
