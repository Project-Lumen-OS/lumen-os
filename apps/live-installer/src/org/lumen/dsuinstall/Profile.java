// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What differs per projector, explicit and keyed on ro.boot.xgimi.modelname (never on product/device: the Z9X,
 * X50 and RS30 all report horse_popular). Sources: gsi-stock analysis (stock dumps),
 * the design notes, installer/lib/devices.conf, skill dev-hb.md.
 *
 * <p>Every profile writes for real only on a LIVE row of {@link Revisions} (model code x stock version): HB G0130
 * on 6.16.24 / 6.17.12 and G0148 on 6.17.12, Z9X G0082 on 6.15.58 / 6.15.62 (decision 2026-11-11, his unit),
 * X50 Ultra G0111 on 1.2.64 (2026-11-13, gsi-stock analysis; the Ultra Max G0100 behind
 * Revisions.G0100_LIVE, on since 2026-11-24: 1.2.64, 1.2.66 and 1.3.38 as the G0111). DRY rows plan and
 * dry-run, every other stock version is refused. The TITAN Noir H0061, Pro H0062 and Max H0063 have DRY rows and are
 * LIVE on 1.3.38 (2026-11-29). Every RS model (the RS 20 recipe's HIDL models with the T10, the RS30 recipe's
 * 32-bit models) has its own profile and LIVE rows on its known stock versions (2026-12-16). MIRA, AURA and the
 * Play 6 are refused with the reason.
 */
public final class Profile {
    public final String id, model, name;
    /** shared from the stock slot (read-only erofs), dropped from the new table, fresh in free space */
    public final List<String> share, drop;
    public final int blobsSize;
    /** "aidl": service call IBootControl; "bootctl": the image's /system/bin/bootctl (HIDL boot@1.2 on the HB) */
    public final String hal;
    public final String dataFs;
    public final boolean arm64;
    /** the allow-list of the codec / audio files in the running image (the file its blobs reader checks at boot) */
    public final String allowList;
    /**
     * true: the image's eye guard keeps the picture dark while the stock eye-protection switch is off (the X50
     * family: LumenEyeGuard, the switch published by its projector app in {@link Engine#EYE_PROP}), so the install
     * needs that switch on.
     */
    public final boolean eyeSwitch;
    /**
     * The X50 family (one image recipe, ro.lumen.image_family=x50): the ro.lumen.device of this model's own image (g0111,
     * g0100, h0061, h0062, h0063). Null for the HB and the Z9X, whose images say who they are in their own way.
     */
    public final String familyImage;
    /**
     * The ro.lumen.image_family the image of a {@link #familyImage} model must carry: the X50 family's own value, "" for
     * the 32-bit RS30 recipe (it sets none); null: not checked (the RS 20 recipe's images, told apart by their device and
     * ABI). Null without a familyImage.
     */
    public final String imageFamily;

    /**
     * How each boot-chain partition of the XGIMI set names its stock build ({@link SlotSet}). Empty: a differing set is
     * always copied from the running slot (apps/core/lumen-fwcopy). Else slot t may keep its own stock build, unwritten,
     * when every mark names one other build of {@link Revisions} that shares the running build's boot chain.
     */
    public final List<SlotMark> marks;
    /**
     * The part of the XGIMI set the running stock vendor reads (its config): copied s -> t even when slot t keeps
     * another stock build's boot chain ({@link SlotSet}); the rest of the set stays slot t's own then.
     */
    public final List<String> vendorPaired;

    Profile(String id, String model, String name, List<String> share, List<String> drop, int blobsSize, String hal,
            String dataFs, boolean arm64, String allowList, boolean eyeSwitch) {
        this(id, model, name, share, drop, blobsSize, hal, dataFs, arm64, allowList, eyeSwitch, null);
    }

    Profile(String id, String model, String name, List<String> share, List<String> drop, int blobsSize, String hal,
            String dataFs, boolean arm64, String allowList, boolean eyeSwitch, String familyImage) {
        this(id, model, name, share, drop, blobsSize, hal, dataFs, arm64, allowList, eyeSwitch, familyImage,
                Collections.emptyList(), Collections.emptyList());
    }

    Profile(String id, String model, String name, List<String> share, List<String> drop, int blobsSize, String hal,
            String dataFs, boolean arm64, String allowList, boolean eyeSwitch, String familyImage,
            List<SlotMark> marks, List<String> vendorPaired) {
        this(id, model, name, share, drop, blobsSize, hal, dataFs, arm64, allowList, eyeSwitch, familyImage,
                familyImage == null ? null : "x50", marks, vendorPaired);
    }

    Profile(String id, String model, String name, List<String> share, List<String> drop, int blobsSize, String hal,
            String dataFs, boolean arm64, String allowList, boolean eyeSwitch, String familyImage, String imageFamily,
            List<SlotMark> marks, List<String> vendorPaired) {
        this.marks = marks; this.vendorPaired = vendorPaired;
        this.id = id; this.model = model; this.name = name; this.share = share; this.drop = drop;
        this.blobsSize = blobsSize; this.hal = hal;
        this.dataFs = dataFs; this.arm64 = arm64; this.allowList = allowList;
        this.eyeSwitch = eyeSwitch; this.familyImage = familyImage; this.imageFamily = imageFamily;
    }

    /** Another model of the X50 family: the X50 Ultra data with its own identity and its own image codename. */
    static Profile x50Family(String id, String model, String name, String image) {
        return new Profile(id, model, name, X50.share, X50.drop, X50.blobsSize, X50.hal, X50.dataFs, X50.arm64, X50.allowList,
                X50.eyeSwitch, image);
    }

    /**
     * A model whose image is built for it alone (ro.lumen.device = its codename, the model code in small letters) on the
     * partition rules of the X50 family: vendor, product and system_ext kept from the stock slot exactly as Lumen OS Live
     * runs them, system and the blobs fresh, AIDL boot HAL, f2fs /data. The rest is the image's: its ABI, the blobs size
     * and allow-list its reader uses, the eye guard, the ro.lumen.image_family it sets.
     */
    static Profile ownImage(String model, String name, boolean arm64, int blobsSize, String allowList, boolean eyeSwitch,
            String imageFamily) {
        String image = model.toLowerCase(java.util.Locale.ROOT);
        return new Profile(image, model, name, SHARE_LIVE, DROP_ADDON, blobsSize, "aidl", "f2fs", arm64, allowList,
                eyeSwitch, image, imageFamily, Collections.emptyList(), Collections.emptyList());
    }

    /**
     * The HIDL models on the RS 20 recipe (the nine RS 20 codes and the T10 G0070, 2026-12-16: install for good on
     * every RS model): the Z9X chip, fstab and AIDL boot HAL, the X50 family's arm64 base, the Z9X blobs reader settings
     * (release/ota/image/blobs.conf, blobs_allow.txt: 4 MiB, no eye drawer). Stock layout: super 4617928704 with
     * group_oem 4613734400 (a user report lpdump), Virtual A/B with compression, the mt5877 partition pairs; first stage
     * writer 303152c9 (RS 20 v1.6.52, T10 v1.6.3 vendors). Gated by {@link Revisions} per model and stock version.
     */
    static Profile hidlImage(String model, String name) {
        return ownImage(model, name, true, 4 << 20, ALLOW_SHARED, false, null);
    }

    /**
     * The 32-bit models on the RS30 recipe (RS30 old line, the 3.5 Flagship and Highlight lines, 2026-12-16):
     * 32-bit userspace on the X50 layout (the RS30 stock dump analysis and the official FULL OTAs of G0171 v1.1.66 and
     * v1.2.11: the same group_oem 4613734400, VABC lz4, 16 partition list, AIDL boot HAL, fstab shape; a G0171 read live
     * 2026-12-16: slot _a, v1.1.66, the mt5877 by-name pairs), the X50 blobs settings (devices/g0111/image/blobs.conf,
     * the model's allow-list at the X50 path: 16 MiB with the eye drawer), the eye guard of the X50 family, no
     * ro.lumen.image_family. Their second slot after a stock update aliases the running system: the normal Virtual A/B
     * state the plan already clears (stale *-cow, CowClearTests with a real G0155 head), as on the X50 family.
     */
    static Profile arm32Image(String model, String name) {
        return ownImage(model, name, false, 16 << 20, ALLOW_WITH_EYE, true, "");
    }

    /**
     * Models allowed to write for real without rows in {@link Revisions} (legacy: every profile has rows now, and a
     * profile with rows is gated row by row on (model code, stock version) only). Changing it is the decision.
     */
    public static final List<String> LIVE_MODELS = Collections.singletonList("G0130");

    /** what a model with its own image keeps from the stock slot (as Lumen OS Live runs it) and drops ({@link #ownImage}) */
    static final List<String> SHARE_LIVE = Collections.unmodifiableList(Arrays.asList("vendor", "product", "system_ext"));
    static final List<String> DROP_ADDON = Collections.singletonList("lumen_gapps_addon");

    public static final String VBMETA = "vbmeta";
    /** the allow-list of the shared blobs reader's settings (no eye drawer) */
    public static final String ALLOW_SHARED = "/system/etc/lumen/blobs_allow.txt";
    public static final String ALLOW_Z9X = ALLOW_SHARED;
    /** the allow-list path of the images with the eye drawer (the X50 family's, the RS30 recipe's) */
    public static final String ALLOW_WITH_EYE = "/system/etc/lumen/x50_blobs_allow.txt";
    public static final String ALLOW_X50 = ALLOW_WITH_EYE;
    public static final String SYSTEM = "system", BLOBS = "lumen_blobs";
    /** the stock per-model config partition as the vendor mounts it (one folder per model code, e.g. G0130/) */
    public static final String XGIMICONFIG = "/mnt/vendor/xgimiconfig";

    /**
     * Z9X HB (goat_elegant, MT9660): A13 stock, 32-bit, HIDL boot HAL 1.2, ext4 /data; slot b of stock is empty. Model
     * codes G0130 (this field), G0118 and G0148: which (model, stock version) may do what is {@link Revisions}.
     */
    public static final Profile HB = new Profile("hb", "G0130", "XGIMI Z9X HB",
            Arrays.asList("vendor", "product", "system_ext"),   // KEEP in devices.conf: the image skips them (skip_mount.cfg)
            Collections.singletonList("lumen_gapps_addon"),             // a Lumen source slot's Google add-on is not carried over
            4 << 20, "bootctl", "ext4", false, ALLOW_Z9X, false);

    /**
     * Z9X G0082 (horse_popular, MT9952 / mt5877): A14 stock, arm64, AIDL boot HAL (vendor
     * android.hardware.boot-service.default = AOSP libboot_control, A/B block at misc+0x800, as on the X50), f2fs /data.
     * Gated by {@link Revisions} (LIVE on 6.15.58 and 6.15.62). Same layout as the computer install of the Z9X
     * (installer/lumen-install.sh): system_t + lumen_blobs_t (+ lumen_gapps_addon_t)
     * fresh, vendor shared (read-only erofs, the extents a Lumen OTA also keeps), XGIMI's product / system_ext left out.
     * Static partitions: the HB / X50 rule. boot, dtbo, mboot (boot chain) and tvconfig, tvservice, bootdata (vendor
     * firmware data, chained by vbmeta) must already be equal in both slots and are never written; optee, owl, satf
     * and xgimiconfig are copied s -> t when they differ, so slot t is bit for bit the firmware that boots now.
     * vbmeta_system is neither copied nor compared: vbmeta_t has verification off, so nothing reads it (HB review F5).
     * After a stock update the other slot keeps the older stock build (the update wrote only slot s): slot t may then
     * boot its own static set with the running vendor when the marks name one build of the same boot chain
     * ({@link SlotSet}, {@link Revisions#Z9X_CHAIN}); xgimiconfig follows the vendor, optee / owl / satf stay slot t's.
     */
    public static final Profile Z9X = new Profile("z9x", "G0082", "XGIMI Z9X",
            Collections.singletonList("vendor"),
            Arrays.asList("product", "system_ext", "lumen_gapps_addon"), // the Z9X install deletes XGIMI's product/system_ext
            4 << 20, "aidl", "f2fs", true, ALLOW_Z9X, false, null,
            Arrays.asList(new SlotMark("boot", MarkKind.AVB_PROP, "com.android.build.boot.fingerprint"),
                    new SlotMark("dtbo", MarkKind.AVB_PROP, "com.android.build.dtbo.fingerprint"),
                    new SlotMark("mboot", MarkKind.TEXT, "androidboot.bootloader="),
                    new SlotMark("tvconfig", MarkKind.EXT4_SHA256, "config/dtbo_mapping.ini"),
                    new SlotMark("tvservice", MarkKind.EXT4_SHA256, "glibc/directfb/libdirectfb-1.4.so.0.2.0"),
                    new SlotMark("bootdata", MarkKind.EXT4_SHA256, "config/dtbo_mapping.ini")),
            Collections.singletonList("xgimiconfig"));

    /**
     * Partition base names no write of this engine may ever open, on any projector, whatever a profile says (
     * rules: never vendor / recovery / the eMMC boot areas by their kernel names / GPT / uenv / calibration / project_id;
     * the first boot stage rom_emmc_boot_t only as the planned copy of a model whose stock post-install step writes it,
     * 2026-11-18, apps/core/lumen-fwcopy PostWrite). The write guard of
     * {@link Engine} checks every block-device write against it in both slots ({@code _a}, {@code _b}) and without a
     * suffix. The XGIMI set (boot, dtbo, mboot, tvconfig, tvservice, bootdata and the rest of apps/core/lumen-fwcopy
     * FwSet) is written only as the verified copy from the running slot into slot t (2026-11-15), never on its
     * own; the stock slot's own partitions are refused by the guard separately (only vbmeta_s after the switch: every
     * model's images carry an updater whose updates go to the stock slot).
     */
    public static final List<String> NEVER_WRITE = Collections.unmodifiableList(Arrays.asList(
            "init_boot", "vendor_boot", "recovery", "mmcblk0boot0", "mmcblk0boot1", "mmcblk0", "uenv",
            "xgimicri", "xgimisps", "xgimidatabase", "persist", "project_id", "tvcertificate", "tvcustomer", "frp", "vendor",
            "vendor_dlkm", "odm", "product", "system_ext", "system", "metadata", "userdata", "cache"));

    /**
     * X50 Ultra G0111 (horse_popular like the Z9X; the same partition layout): A14 stock v1.2.64, arm64, AIDL boot HAL
     * (vendor android.hardware.boot-service.default = AOSP libboot_control, A/B block at misc+0x800), f2fs /data.
     * Facts from the full dump of 2026-11-08 (DESIGN.md section 4.1): super holds only the _a partitions; vendor,
     * product, system_ext shared as the installer's x50 profile keeps them (KEEP; the image's skip_mount.cfg skips
     * /product and /system_ext); boot, dtbo, mboot, tvconfig, tvservice, bootdata equal in both slots; optee, owl, satf
     * carry the same image in both slots and differ only past its end, xgimiconfig is the same v1.2.64 tree (slot a
     * mounted, b never): copied s -> t so slot t is bit for bit the slot that boots now (the Z9X rule). 16 MiB blobs
     * with the eye-protection drawer (x50_blobs_allow.txt). Updates go to the stock slot (2026-11-14: the image
     * carries the shared updater, rules.md 2.34): after the verified switch vbmeta_s becomes the stock vbmeta with flags
     * 3, so the first update into slot s boots; the stock system there is gone with that update and the XGIMI USB stick
     * is the way back. Gated by {@link Revisions} (LIVE on 1.2.64, 2026-11-13).
     */
    public static final Profile X50 = new Profile("x50", "G0111", "XGIMI X50 Ultra",
            Arrays.asList("vendor", "product", "system_ext"),
            Collections.singletonList("lumen_gapps_addon"),
            16 << 20, "aidl", "f2fs", true, ALLOW_X50, true, "g0111");

    /**
     * X50 Ultra Max G0100: the same XGIMI firmware build as the X50 Ultra (XR03E.bin = XR04E.bin, equal md5 and size at
     * 1.2.54 and 1.2.64: the same GPT, super layout, boot chain, kernel, vendor and blobs allow-list; the model is
     * chosen at boot by ro.boot.xgimi.modelname), its own image g0100 (devices/g0100). The X50 data; gated by
     * {@link Revisions} on its own rows (stock product Product_dianamax, config folder G0100). Its images carry the
     * updater too (channel x50max-test), so its updates go to the stock slot as on the Ultra.
     */
    public static final Profile X50MAX = x50Family("x50max", "G0100", "XGIMI X50 Ultra Max", "g0100");

    /**
     * XGIMI TITAN Noir H0061 (Product_dianahy): the smallest TITAN Noir on the very build of the Pro and the Max (its
     * own update name XR06EOS, the same file on the XGIMI server; the model is chosen at boot from xgimiconfig/H0061, whose
     * feature.xml and settings tree are the Pro's). The X50 data with its own image h0061 (devices/h0061); LIVE on 1.3.38
     * like the Pro (2026-11-29).
     */
    public static final Profile TITAN_NOIR = x50Family("titannoir", "H0061", "XGIMI TITAN Noir", "h0061");

    /**
     * XGIMI TITAN Noir Pro H0062 (Product_dianahypro): the overseas X50 Ultra on the same XGIMI firmware line (overseas
     * OTAs XR03EOS V1.2.54 / V1.2.99 against the G0111 dump, gsi-stock analysis: the same kernel and
     * kernel config, boot ramdisk, fstab, boot HAL, super group, partition list and codec files; its config folder H0062
     * ships in every X50 build). The X50 data with its own image h0062 (devices/h0062); gated by {@link Revisions} on its
     * own rows: LIVE on 1.3.38 (2026-11-29, no unit read: gsi-stock analysis), check and dry run on
     * 1.2.99 and 1.2.54. Its images carry the shared updater (channel titanpro-test on the tag x50), so
     * its updates go to the stock slot as on the X50 and the stock vbmeta opens after the switch.
     */
    public static final Profile TITAN_PRO = x50Family("titanpro", "H0062", "XGIMI TITAN Noir Pro", "h0062");

    /**
     * XGIMI TITAN Noir Max H0063 (Product_dianahymax): the overseas X50 Ultra Max on the very build of the TITAN Noir Pro
     * (the official XR03EOS file is its own update name; the model is chosen at boot from xgimiconfig/H0063). The X50
     * data with its own image h0063 (devices/h0063); LIVE on 1.3.38 (2026-11-29), check and dry run only on the other
     * versions. Its images carry the shared updater like the Pro's.
     */
    public static final Profile TITAN_MAX = x50Family("titanmax", "H0063", "XGIMI TITAN Noir Max", "h0063");

    /** The HIDL models of the RS 20 recipe, one profile each ({@link #hidlImage}); names from devices/&lt;code&gt;/model.toml. */
    public static final List<Profile> HIDL_IMAGES = Collections.unmodifiableList(Arrays.asList(
            hidlImage("G0063", "XGIMI RS 20 Plus"), hidlImage("G0067", "XGIMI RS 20 Ultra"),
            hidlImage("G0077", "XGIMI RS 20 Pro Master"), hidlImage("G0078", "XGIMI RS 20 Ultra Master"),
            hidlImage("G0079", "XGIMI RS 20 Plus Highlight"), hidlImage("G0086", "XGIMI RS 20 Plus New"),
            hidlImage("G0087", "XGIMI RS 20"), hidlImage("G0088", "XGIMI RS 20 Pro"),
            hidlImage("G0089", "XGIMI RS 20 Pro Max Highlight"), hidlImage("G0070", "XGIMI T10")));

    /** The 32-bit models of the RS30 recipe, one profile each ({@link #arm32Image}). */
    public static final List<Profile> ARM32_IMAGES = Collections.unmodifiableList(Arrays.asList(
            arm32Image("G0155", "XGIMI RS30 Ultra Max Flagship"), arm32Image("G0169", "XGIMI RS30 Ultra Flagship"),
            arm32Image("G0171", "XGIMI RS30 Pro Flagship"), arm32Image("G0168", "XGIMI RS30 Pro Highlight"),
            arm32Image("G0170", "XGIMI RS30 Ultra Highlight"), arm32Image("G0114", "XGIMI RS30 Ultra"),
            arm32Image("G0115", "XGIMI RS30 Ultra Max"), arm32Image("G0124", "XGIMI RS30 Pro Max"),
            arm32Image("G0125", "XGIMI RS30 Pro")));

    /** null + reason for every model this engine must never touch. */
    public static String refusal(String model) {
        if (model == null || model.isEmpty()) return "the projector model is unknown (no ro.boot.xgimi.modelname)";
        switch (model) {
            case "G0104":
            case "G0109":
            case "G0110": return "XGIMI MIRA and AURA: Lumen OS Live only, the install for good is not opened for this model";
            case "G0058": return "XGIMI Play 6: one slot only, no DSU";
            default: return null;
        }
    }

    public static Profile of(String model) {
        if (refusal(model) != null) return null;
        // a projector sold under several model codes (the HB: G0130, G0118, G0148): every code of its rows in Revisions
        for (Profile p : ALL) if (p.model.equals(model) || Revisions.models(p.id).contains(model)) return p;
        return null;
    }

    /** every profile this installer knows, in lookup order */
    public static final List<Profile> ALL = all();

    private static List<Profile> all() {
        List<Profile> out = new java.util.ArrayList<>(Arrays.asList(HB, Z9X, X50, X50MAX, TITAN_NOIR, TITAN_PRO, TITAN_MAX));
        out.addAll(HIDL_IMAGES);
        out.addAll(ARM32_IMAGES);
        return Collections.unmodifiableList(out);
    }

    public boolean live() { return LIVE_MODELS.contains(model); }

    /** The running (DSU) image is Lumen OS for THIS projector. null = yes, else why not. */
    public String imageMismatch(Device d) {
        String dev = d.prop("ro.lumen.device");
        String abi64 = d.prop("ro.product.cpu.abilist64");
        if ("hb".equals(id)) {
            if (!"goat_elegant".equals(dev)) return "the running image is not Lumen OS for the Z9X HB (ro.lumen.device=" + dev + ")";
            if (!abi64.isEmpty()) return "the running image is 64-bit; the HB runs 32-bit only";
        } else if ("z9x".equals(id)) {
            if (!dev.isEmpty()) return "the running image is Lumen OS for " + dev + ", not for the Z9X";
            if (d.prop("ro.lumen.version").isEmpty()) return "the running image is not Lumen OS for the Z9X (no ro.lumen.version)";
            if (abi64.isEmpty()) return "the running image is 32-bit; the Z9X image is 64-bit";
            if (!"z9x".equals(d.prop("ro.lumen.image_family"))) return "the running image is not the Z9X build (ro.lumen.image_family=" + d.prop("ro.lumen.image_family") + ")";
        } else if (familyImage != null) {
            if (!familyImage.equals(dev)) return "the running image is not Lumen OS for the " + name + " (ro.lumen.device=" + dev + ")";
            if (imageFamily != null && !imageFamily.equals(d.prop("ro.lumen.image_family"))) return "the running image is not the build of the " + name
                    + " (ro.lumen.image_family=" + d.prop("ro.lumen.image_family") + ", its build says '" + imageFamily + "')";
            if (arm64 && abi64.isEmpty()) return "the running image is 32-bit; the " + name + " image is 64-bit";
            if (!arm64 && !abi64.isEmpty()) return "the running image is 64-bit; the " + name + " runs 32-bit only";
        }
        return null;
    }
}
