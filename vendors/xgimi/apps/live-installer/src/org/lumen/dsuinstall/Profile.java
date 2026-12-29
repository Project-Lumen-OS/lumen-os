// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * What the install has to know about the partitions of a projector and about its image. A projector is told by
 * ro.boot.xgimi.modelname (never by product/device: the Z9X, X50 and RS30 all report horse_popular).
 *
 * <p>Which projectors there are, and which layout each one has, is said by its description, devices/&lt;code&gt;/model.toml
 * ({@code layout} in [installer]; {@link InstallModels} is made of it). A layout is one of the functions here:
 * {@link #hb}, {@link #z9x}, {@link #x50}, {@link #rs20}, {@link #rs30} and {@link #single}. On which stock version one may be installed is
 * decided by {@link Revisions} alone.
 */
public final class Profile {
    public final String id, model, name;
    /** shared from the stock slot (read-only erofs), dropped from the new table, fresh in free space */
    public final List<String> share, drop;
    public final int blobsSize;
    /** "aidl": service call IBootControl; "bootctl": the image's /system/bin/bootctl (HIDL boot@1.2 on the HB) */
    public final String hal;
    public final boolean arm64;
    /** the allow-list of the codec / audio files in the running image (the file its blobs reader checks at boot) */
    public final String allowList;
    /**
     * true: the image's eye guard keeps the picture dark while the stock eye-protection switch is off (the MT9681
     * projectors: LumenEyeGuard, the switch published by its projector app in {@link Engine#EYE_PROP}), so the install
     * needs that switch on.
     */
    public final boolean eyeSwitch;
    /** the ro.lumen.device of this projector's own image, "" for an image that names no device (the Z9X) */
    public final String image;
    /** the ro.lumen.image_family of that image, "" when it sets none, null when it is not checked */
    public final String imageFamily;
    /**
     * How each boot-chain partition of the XGIMI set names its stock build ({@link SlotSet}). Empty: a differing set is
     * always copied from the running slot (vendors/xgimi/modules/lumen-fwcopy). Else slot t may keep its own stock build, unwritten,
     * when every mark names one other build of {@link StockBuilds} that shares the running build's boot chain.
     */
    public final List<SlotMark> marks;
    /**
     * The part of the XGIMI set the running stock vendor reads (its config): copied s -> t even when slot t keeps
     * another stock build's boot chain ({@link SlotSet}); the rest of the set stays slot t's own then.
     */
    public final List<String> vendorPaired;
    /** The partition beside the stock that Lumen OS goes to on a projector with one half ({@link Spare}), null for one with two. */
    public final String spare;

    private Profile(String id, String model, String name, List<String> share, List<String> drop, int blobsSize, String hal,
            boolean arm64, String allowList, boolean eyeSwitch, String image, String imageFamily,
            List<SlotMark> marks, List<String> vendorPaired, String spare) {
        this.spare = spare;
        this.marks = marks; this.vendorPaired = vendorPaired;
        this.id = id; this.model = model; this.name = name; this.share = share; this.drop = drop;
        this.blobsSize = blobsSize; this.hal = hal;
        this.arm64 = arm64; this.allowList = allowList;
        this.eyeSwitch = eyeSwitch; this.image = image; this.imageFamily = imageFamily;
    }

    /** whether this partition is of the boot chain whose marks name a stock build */
    boolean isMarked(String part) { return marks.stream().anyMatch(m -> m.part.equals(part)); }

    /** vendor, product and system_ext stay as the stock slot has them, just as Lumen OS Live runs them (the image's skip_mount.cfg skips the last two) */
    private static final List<String> SHARE_LIVE = Collections.unmodifiableList(Arrays.asList("vendor", "product", "system_ext"));
    /** the Google add-on of a Lumen source slot is not carried over */
    private static final List<String> DROP_ADDON = Collections.singletonList("lumen_gapps_addon");

    public static final String VBMETA = "vbmeta";
    /** the allow-list of the shared blobs reader's settings (no eye drawer) */
    public static final String ALLOW_SHARED = "/system/etc/lumen/blobs_allow.txt";
    /** the allow-list path of the images with the eye drawer (the X50 line's, the RS30 recipe's) */
    public static final String ALLOW_WITH_EYE = "/system/etc/lumen/x50_blobs_allow.txt";
    public static final String SYSTEM = "system", BLOBS = "lumen_blobs";
    /** the stock per-model config partition as the vendor mounts it (one folder per model code, e.g. G0130/) */
    public static final String XGIMICONFIG = "/mnt/vendor/xgimiconfig";

    /**
     * Z9X HB (goat_elegant, MT9660): A13 stock, 32-bit, HIDL boot HAL 1.2, ext4 /data; slot b of stock is empty. One image
     * for three model codes, of which the first one is the {@link #model}.
     */
    static Profile hb(String id, String model, String name) {
        return new Profile(id, model, name, SHARE_LIVE, DROP_ADDON, 4 << 20, "bootctl", false, ALLOW_SHARED, false,
                "goat_elegant", null, Collections.emptyList(), Collections.emptyList(), null);
    }

    /**
     * Z9X G0082 (horse_popular, MT9952 / mt5877): A14 stock, arm64, AIDL boot HAL (vendor
     * android.hardware.boot-service.default = AOSP libboot_control, A/B block at misc+0x800, as on the X50), f2fs /data.
     * The layout: system_t + lumen_blobs_t (+ lumen_gapps_addon_t)
     * fresh, vendor shared (read-only erofs, the extents a Lumen OTA also keeps), XGIMI's product / system_ext left out.
     * Static partitions: the HB / X50 rule. boot, dtbo, mboot (boot chain) and tvconfig, tvservice, bootdata (vendor
     * firmware data, chained by vbmeta) must already be equal in both slots and are never written; optee, owl, satf
     * and xgimiconfig are copied s -> t when they differ, so slot t is bit for bit the firmware that boots now.
     * vbmeta_system is neither copied nor compared: vbmeta_t has verification off, so nothing reads it (HB review F5).
     * After a stock update the other slot keeps the older stock build (the update wrote only slot s): slot t may then
     * boot its own static set with the running vendor when the marks name one build of the same boot chain
     * ({@link SlotSet}, {@link StockBuilds#CHAIN}); xgimiconfig follows the vendor, optee / owl / satf stay slot t's.
     */
    static Profile z9x(String id, String model, String name) {
        return new Profile(id, model, name, Collections.singletonList("vendor"),
                Arrays.asList("product", "system_ext", "lumen_gapps_addon"), // the Z9X install deletes XGIMI's product/system_ext
                4 << 20, "aidl", true, ALLOW_SHARED, false, "", "z9x",
                Arrays.asList(new SlotMark("boot", MarkKind.AVB_PROP, "com.android.build.boot.fingerprint"),
                        new SlotMark("dtbo", MarkKind.AVB_PROP, "com.android.build.dtbo.fingerprint"),
                        new SlotMark("mboot", MarkKind.TEXT, "androidboot.bootloader="),
                        new SlotMark("tvconfig", MarkKind.EXT4_SHA256, "config/dtbo_mapping.ini"),
                        new SlotMark("tvservice", MarkKind.EXT4_SHA256, "glibc/directfb/libdirectfb-1.4.so.0.2.0"),
                        new SlotMark("bootdata", MarkKind.EXT4_SHA256, "config/dtbo_mapping.ini")),
                Collections.singletonList("xgimiconfig"), null);
    }

    /**
     * A model whose image is built for it alone (ro.lumen.device = the model code in small letters) on the partition rules
     * of the X50 line: AIDL boot HAL (vendor android.hardware.boot-service.default = AOSP libboot_control, A/B block at
     * misc+0x800), f2fs /data, system and the blobs fresh. The rest is the image's: its ABI, the blobs size and allow-list
     * its reader uses, the eye guard, the ro.lumen.image_family it sets. /data has to be the f2fs of the fstab in the first stage
     * ramdisk (fstab.mt9681 of the stock v1.2.64, the live mounts of a G0111 too): Android formats it again only when its first
     * 4 KiB are wiped, so an ext4 one would stay unmounted, and the start would hang.
     */
    private static Profile ownImage(String id, String model, String name, boolean arm64, int blobsSize, String allowList, boolean eyeSwitch,
            String imageFamily) {
        return new Profile(id, model, name, SHARE_LIVE, DROP_ADDON, blobsSize, "aidl", arm64, allowList, eyeSwitch,
                model.toLowerCase(Locale.ROOT), imageFamily, Collections.emptyList(), Collections.emptyList(), null);
    }

    /**
     * The X50 line: the X50 Ultra and Ultra Max and the three TITAN Noir. Facts from the full dump of a G0111 on 1.2.64
     * (DESIGN.md section 4.1), the others run the same firmware build and are told apart at boot by their model code: super
     * holds only the _a partitions; boot, dtbo, mboot, tvconfig, tvservice, bootdata equal in both slots; optee, owl, satf
     * carry the same image in both slots and differ only past its end, xgimiconfig is the same tree (slot a mounted, b
     * never): copied s -> t so slot t is bit for bit the slot that boots now (the Z9X rule). 16 MiB blobs with the
     * eye-protection drawer (x50_blobs_allow.txt). Updates go to the stock slot: after the verified switch vbmeta_s becomes
     * the stock vbmeta with flags 3, so the first update into slot s boots; the stock system there is gone with that update
     * and the XGIMI USB stick is the way back.
     */
    static Profile x50(String id, String model, String name) {
        return ownImage(id, model, name, true, 16 << 20, ALLOW_WITH_EYE, true, "x50");
    }

    /**
     * The HIDL models of the RS 20 recipe (the RS 20 codes and the T10): the Z9X chip, fstab and AIDL boot HAL, the X50
     * line's arm64 base, the Z9X blobs reader settings (release/ota/image/blobs.conf, blobs_allow.txt: 4 MiB, no eye
     * drawer). Stock layout: super 4617928704 with group_oem 4613734400, Virtual A/B with
     * compression, the mt5877 partition pairs; first stage writer 303152c9 (RS 20 v1.6.52, T10 v1.6.3 vendors). Their
     * image says the image family of the Z9X, so it is told by its device and ABI alone.
     */
    static Profile rs20(String id, String model, String name) {
        return ownImage(id, model, name, true, 4 << 20, ALLOW_SHARED, false, null);
    }

    /**
     * The 32-bit models of the RS30 recipe (RS30 old line, the 3.5 Flagship and Highlight lines): 32-bit userspace on the
     * X50 layout (the RS30 stock dump analysis and the official FULL OTAs of G0171 v1.1.66 and v1.2.11: the same group_oem
     * 4613734400, VABC lz4, 16 partition list, AIDL boot HAL, fstab shape, first stage writer 288c51e8; a G0171 read live
     * 2026-12-16: slot _a, v1.1.66, the mt5877 by-name pairs), the X50 blobs settings (vendors/xgimi/platforms/mt9681/image/blobs.conf,
     * the model's allow-list at the X50 path: 16 MiB with the eye drawer), the eye guard of the X50 line, no
     * ro.lumen.image_family. Their second slot after a stock update aliases the running system: the normal Virtual A/B
     * state the plan already clears (stale *-cow, CowClearTest), as on the X50 line.
     */
    static Profile rs30(String id, String model, String name) {
        return ownImage(id, model, name, false, 16 << 20, ALLOW_WITH_EYE, true, "");
    }

    /**
     * A projector with one half (the Play 6, MT5889): no slots, no vbmeta, no boot HAL, a 32-bit Android 11 stock with system and vendor in super, and a
     * cache of 2.8 GB that it hardly uses. Its vendor stays where it is, and the codec files come from there at every start.
     */
    static Profile single(String id, String model, String name) {
        return new Profile(id, model, name, Collections.emptyList(), Collections.emptyList(), 0, "none", false, "", false, id, null,
                Collections.emptyList(), Collections.emptyList(), "cache");
    }

    /** where the stock vendor says the name of its product: that of a projector with one half is older and has another word */
    String productProp() { return spare == null ? "ro.vendor.xgimi.product.name" : "ro.xgimi.product.name"; }

    /**
     * Partition base names no write of this engine may ever open, on any projector, whatever a profile says (
     * rules: never vendor / recovery / the eMMC boot areas by their kernel names / GPT / uenv / calibration / project_id;
     * the first boot stage rom_emmc_boot_t only as the planned copy of a model whose stock post-install step writes it,
     * 2026-11-18, vendors/xgimi/modules/lumen-fwcopy PostWrite). The write guard of
     * {@link Engine} checks every block-device write against it in both slots ({@code _a}, {@code _b}) and without a
     * suffix. The XGIMI set (boot, dtbo, mboot, tvconfig, tvservice, bootdata and the rest of vendors/xgimi/modules/lumen-fwcopy
     * FwSet) is written only as the verified copy from the running slot into slot t (2026-11-15), never on its
     * own; the stock slot's own partitions are refused by the guard separately (only vbmeta_s after the switch: every
     * model's images carry an updater whose updates go to the stock slot). On a projector with one half {@link Spare#why} lists the few writes there are.
     */
    public static final List<String> NEVER_WRITE = Collections.unmodifiableList(Arrays.asList(
            "init_boot", "vendor_boot", "recovery", "mmcblk0boot0", "mmcblk0boot1", "mmcblk0", "uenv",
            "xgimicri", "xgimisps", "xgimidatabase", "persist", "project_id", "tvcertificate", "tvcustomer", "frp", "vendor",
            "vendor_dlkm", "odm", "product", "system_ext", "system", "metadata", "userdata", "cache"));

    /** every projector this installer knows */
    public static final List<Profile> ALL = Collections.unmodifiableList(InstallModels.profiles());

    /** the profile of a model code, null for a projector that this installer must never touch. One image can serve several codes (the HB) */
    public static Profile of(String model) {
        for (Profile p : ALL) if (p.model.equals(model) || Revisions.models(p.id).contains(model)) return p;
        return null;
    }

    /** The running (DSU) image is Lumen OS for THIS projector. null = yes, else why not. */
    public String imageMismatch(Device d) {
        String dev = d.prop("ro.lumen.device"), family = d.prop("ro.lumen.image_family");
        boolean is64 = !d.prop("ro.product.cpu.abilist64").isEmpty();
        // an image that names no device has to say at least that it is Lumen OS
        if (!image.equals(dev) || image.isEmpty() && d.prop("ro.lumen.version").isEmpty())
            return "the running image is not Lumen OS for the " + name + " (ro.lumen.device=" + dev + ", ro.lumen.version=" + d.prop("ro.lumen.version") + ")";
        if (imageFamily != null && !imageFamily.equals(family))
            return "the running image is not the build of the " + name + " (ro.lumen.image_family=" + family + ", its build says '" + imageFamily + "')";
        if (arm64 != is64) return "the running image is " + (is64 ? "64" : "32") + "-bit; the " + name + " runs a " + (arm64 ? "64" : "32") + "-bit one";
        return null;
    }
}
