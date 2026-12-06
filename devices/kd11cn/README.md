# JMGO KD11CN (N5S Ultra Max): Lumen OS Live test images

The first projector of another vendor (docs/architecture/ADD_A_PROJECTOR.md section C): vendor `vendors/jmgo`
(vendor.conf and the dump reader `tools/dump_reader.py`; with one model the vendor's and the family's keys stay in
`model.toml`), this model
as data. Private TEST images only (`kd11cn-tN`, Lumen OS Live): no install, no OTA, no release, no installer row.

## Stock facts (dump of a unit on 1.1.52.6, Android 14 userdebug, slot a)

- MT9681 (`ro.jmgo.platform`), `ro.board.platform` mt5877, `ro.boot.hardware` mt9952, VNDK 34, arm64 + arm32
  (zygote64_32), kernel 5.15, `ro.dalvik.vm.enable_uffd_gc=false`, SELinux permissive (bootloader command line).
- Dynamic partitions with virtual A/B (compression, userspace snapshots); super holds system_a, vendor_a,
  product_a, system_ext_a (erofs) and the -cow leftovers of a merged update. /data f2fs with file and metadata
  encryption, checkpoint=fs. The fstab's system line: `avb=vbmeta_system,avb_keys=/avb/q-gsi...`; the ramdisk has no
  /avb keys, so a Lumen OS Live image needs an unlocked bootloader (orange): the tester's unit is unlocked.
- Vendor HALs: 49 of the 50 HALs of the XGIMI X50 Ultra (G0111) vendor are the same; JMGO has no XGIMI gmpf and adds
  `vendor.hardware.jmgohwmanager@1.0` (HIDL), the MediaTek TV API (mtktvapi, mtktvapicustom), networkproxy, cmpb and
  sensors.
- The projector features of stock (autofocus, keystone, light, eye protection, HDMI input MtkTvInput, the
  jmgomiddle system API) live in system_ext apps, which a Lumen OS Live start does not mount (the base's
  skip_mount.cfg): this image has none of them.

## What the image is

The shared MT9681 recipe (`devices/g0111/image/steps.tsv`) without the capabilities `xgimi` and `apps`
(`flags_off`): the Z9X 1.0.9 base with its platform set on this model's key and its own apps, the shared image parts
(Wi-Fi Direct APEX, boot animation, first start settings, Lumen Play, the Google sign-in helper, the blobs reader)
and this model's rows (`image/model_steps.tsv`, `image/model_verify.tsv`): the codec and audio files read
read-only from the stock slot (`image/kd11cn_blobs_allow.txt`) and the stock key layouts without JMGO's own key
labels (`image/keylayout`, made by `vendors/jmgo/tools/dump_reader.py keylayouts`).
