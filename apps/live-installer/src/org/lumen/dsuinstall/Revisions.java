// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which stock revisions of a projector may take the install from a DSU try. Data, not code: one row per
 * (profile, model code, stock version) with the verdict and the per-revision quirks; the engine and the app only
 * look rows up. A profile listed here ({@link #has}) is gated row by row: its models are exactly the model codes of
 * its rows, and {@link Profile#LIVE_MODELS} alone no longer opens a real write for it.
 *
 * <p>The Z9X HB (goat_elegant, MT9660) ships under three model codes, G0130, G0118 and G0148, on stock firmware
 * 6.16.24 and 6.17.12 (skill dev-hb.md; gsi-stock analysis is the support matrix this table
 * follows, section 5). Lumen rule 2026-11-09: the matrix decides; a real write only for a LIVE row, DRY rows get the
 * check and the dry run, REFUSE rows not even the check. 2026-11-10: G0130 on 6.16.24 and on 6.17.12 LIVE (this
 * image carries the 6.17.12 changes of the matrix). 2026-11-11 (public HB beta 1.0.10-beta9): G0148 on 6.17.12
 * LIVE too, before a live G0148 test, the maintainer accepts that risk (the one switch {@link #G0148_LIVE}); G0148 on 6.16.24
 * stays refused. 2026-12-01 (next HB beta): G0118 (the Z9X Flagship edition) on 6.17.12 LIVE as well:
 * its stock reports (a user report and five more) give boot, dtbo, mboot, vbmeta, tvconfig, tvservice, the super layout, the
 * kernel and the vendor byte for byte equal to the G0148 6.17.12 dump; only its xgimiconfig/G0118 differs (a TI speaker
 * amplifier where the G0148 has an Awinic one, one cooling value), which the vendor reads itself. G0118 on 6.16.24 stays
 * refused (no unit on it was ever read). A model code that is not in the table is refused by {@link Profile#of} ("not
 * supported").
 *
 * <p>The Z9X (G0082) is gated the same way since 2026-11-11 (decision: a real install on his unit on stock
 * 6.15.58): LIVE on 6.15.58 and 6.15.62, DRY on 6.15.19, every other version refused.
 *
 * <p>The X50 Ultra (G0111) and the X50 Ultra Max (G0100), one XGIMI firmware build for both, are gated the same way
 * since 2026-11-13 ("do everything so it can be installed"; every precondition and the write plan in
 * gsi-stock analysis): the G0111 LIVE on 1.2.64 (the full dump of a G0111 on 1.2.64 and the official
 * XR04E V1.2.64 restore file), DRY on 1.2.54 (no unit on 1.2.54 was ever read) and on 1.3.38 (2026-11-20: the official
 * FULL OTA checked file by file against 1.2.64, gsi-stock analysis, no unit read), every other version refused. The
 * G0100 has the same rows behind {@link #G0100_LIVE}, on since 2026-11-24 (install for good on the Ultra Max too).
 * 1.2.66 (the build of 2026-07-03, XR04E = XR03E: one object for both): LIVE as 1.2.64, held file by file against the
 * full 1.2.64 dump the 1.2.64 rows rest on (stock analysis): the same super layout and partition sizes,
 * fstab, boot HAL, first stage writer, dtb, xgimiconfig, system and system_ext files (all eleven blobs sources), gmpf
 * library and code table; a Lumen Installer dump of a G0111 on it (a user report) shows the unit side.
 *
 * <p>The XGIMI TITAN Noir (H0061), Pro (H0062) and Max (H0063), the overseas TITAN Noir line, have DRY rows (1.2.99
 * and 1.2.54, the two overseas FULL OTAs checked in gsi-stock analysis, one build for both models; 1.3.38,
 * the overseas FULL OTA of 2026-11-16 checked in gsi-stock analysis, one file for all three): the trial and
 * the check run, no real install. 2026-11-29: all three on 1.3.38 LIVE without a unit dump (that OTA has the
 * partition layout, the boot HAL, the fstab, the first stage writer and all eleven blobs sources of the X50 v1.3.38,
 * LIVE on the G0111 and the G0100, and the config folders H0061, H0062 and H0063 byte-equal to the X50 v1.3.38 ones,
 * gsi-stock analysis); their images carry the shared updater as the X50 ones do. 1.3.44 (the
 * overseas build of 2026-12-04, one file for all three): LIVE on the same grounds plus a real unit, the official FULL OTA
 * and the rooted stock dump of a TITAN Noir Max that took XGIMI's update (a user report): the same super layout,
 * kernel, dtb, boot HAL, fstab, first stage writer (postinst_mtk 303152c9) and nine of the eleven blobs sources, its
 * own eye-protection pair (alt=v1.3.44 rows), the config folders H0061 to H0063 the 1.3.38 ones but the picture database,
 * the v1.3.38 gmpf table plus 10 appended methods (stock analysis).
 *
 * <p>The stock version is the vendor's {@code ro.vendor.build.version.incremental} ("v6.16.24" on the HB; during a
 * DSU try /vendor is the stock vendor, so the property is the stock one), with the version segment of
 * {@code ro.vendor.build.fingerprint} as the fallback. The Lumen Installer reads the same property on stock.
 */
public final class Revisions {
    /** stock version wildcard: every version of that model without its own row */
    public static final String ANY = "*";

    public static final class Row {
        public final String profile, model, version, label;
        public final RevisionVerdict verdict;
        /** quirk: the stock product name this revision reports (ro.vendor.xgimi.product.name), null = not checked */
        public final String product;
        /** quirk: the blobs allow-list set (set= line) the running image must carry for this stock, null = any */
        public final String blobsSet;
        /** why (English, report line); the app shows its own localized text with model and version */
        public final String note;
        /**
         * The boot chain this stock build shares with other rows (null = none): rows with the same value carry the
         * same MBoot source, kernel build, device tree and firmware data, so the static set of one of them boots
         * with the vendor of another ({@link SlotSet}). The evidence is named where the value is defined.
         */
        public final String chain;
        /** what each static partition of this build says about itself ({@link Profile#marks}): part -> value */
        public final Map<String, String> marks;

        Row(String profile, String model, String label, String version, RevisionVerdict verdict, String product, String blobsSet, String note,
                String chain, Map<String, String> marks) {
            this.profile = profile; this.model = model; this.label = label; this.version = version; this.verdict = verdict;
            this.product = product; this.blobsSet = blobsSet; this.note = note; this.chain = chain; this.marks = marks;
        }

        @Override public String toString() { return profile + " " + model + " " + version + " " + verdict; }
    }

    static Row row(String profile, String model, String label, String version, RevisionVerdict v, String product, String blobsSet, String note) {
        return new Row(profile, model, label, version, v, product, blobsSet, note, null, Collections.emptyMap());
    }

    /** a row whose static partitions are known by their marks (part, value, part, value, ...) and share a boot chain */
    static Row row(String profile, String model, String label, String version, RevisionVerdict v, String product, String blobsSet, String note,
            String chain, String... marks) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < marks.length; i += 2) m.put(marks[i], marks[i + 1]);
        return new Row(profile, model, label, version, v, product, blobsSet, note, chain, Collections.unmodifiableMap(m));
    }

    // the names users see, as devices/goat_elegant/device.conf gives them (name, model_names)
    private static final String HB = "XGIMI Z9X HB", HB_FLAGSHIP = "XGIMI Z9X Flagship (G0118)",
            MATRIX = " (design-notes/HB_REVISIONS_ANALYSIS.md 5)";
    private static final String Z9X = "XGIMI Z9X", Z9X_WHY = " (design-notes/Z9X_DSU_LIVE.md)";
    /** the blobs allow-list set of the Z9X image (tools/ota/image/blobs_allow.txt), the same on 6.15.58 and 6.15.62 */
    public static final String Z9X_BLOBS_SET = "z9x-v61558-b";
    private static final String X50 = "XGIMI X50 Ultra", X50MAX = "XGIMI X50 Ultra Max", X50_WHY = " (design-notes/X50_INSTALL_OPEN.md)";
    private static final String X50_1338_WHY = " (design-notes/X50_INSTALL_OPEN.md, X50_FW_1.3.38.md)";
    private static final String FW1266_WHY = " (design-notes/X50_INSTALL_OPEN.md, research/gsi/G0111_FW_1.2.66.md)";
    private static final String TITAN = "XGIMI TITAN Noir Pro", TITAN_MAX = "XGIMI TITAN Noir Max", TITAN_NOIR = "XGIMI TITAN Noir";
    private static final String TITAN_WHY = " (design-notes/H0062_TITAN_NOIR.md)", TITAN_NOIR_WHY = " (design-notes/H0061_TITAN_NOIR.md, H0062_TITAN_NOIR.md)";
    private static final String TITAN_1338_WHY = " (design-notes/H0062_TITAN_NOIR.md, H0063_FW_1.3.38.md)";
    private static final String TITAN_1344_WHY = " (design-notes/H0062_TITAN_NOIR.md, research/gsi/H0063_FW_1.3.44.md)";
    /**
     * the blobs allow-list set of the X50 family image (devices/g0111/image/x50_blobs_allow.txt): the 1.2.64 files, with
     * alt= copies of the 1.2.54, the overseas 1.2.99 and the 1.3.38 eye-protection pairs
     */
    public static final String X50_BLOBS_SET = "x50-v1264-c";
    /** the note of every LIVE row of an RS model (2026-12-16) */
    private static final String OWN_LIVE = "install for good opened on every RS model (2026-12-16): the official stock build its image is made for";
    /** the note of every RS model's other versions; the caller closes the list of versions with ")" */
    private static final String OWN_REFUSE = "this stock firmware of the model is not supported (only ";
    private static final String HIDL_WHY = " (Profile.hidlImage: the Z9X layout and first stage writer 303152c9, RS 20 v1.6.52 and T10 v1.6.3 vendors)";
    private static final String ARM32_WHY = " (Profile.arm32Image: the X50 layout on 32-bit userspace, first stage writer 288c51e8, a G0171 on 1.1.66 read live 2026-12-16)";

    /**
     * The one switch of the G0100 real write. 2026-11-11: trial only until a dump of a real Ultra Max is checked.
     * 2026-11-13 (beta4, after the independent review the design notes): still false, the X50 Ultra
     * opens, the Ultra Max stays trial only until a real Ultra Max dump is checked. The engine path is the X50 one (the
     * Ultra Max runs the X50 Ultra firmware build byte for byte, XR03E.bin = XR04E.bin), so true is the whole change once
     * that dump is in. false = check and dry run only on the G0100. The host test pins the value.
     * 2026-11-24: true (install allowed on the X50 Ultra Max), the G0100 installs on 1.2.64, 1.2.66 and 1.3.38 as the G0111.
     */
    public static final boolean G0100_LIVE = true;
    /** the build fingerprint of a Z9X stock boot and dtbo image (AVB footer property), around its build stamp */
    static final String Z9X_FP = "MediaTek/mt5877_an64_db/mt5877:14/UQ1A.240105.004.A1/xgimi", Z9X_FP_END = ":user/test-keys";
    /**
     * The boot chain of Z9X stock 6.15.19, 6.15.58 and 6.15.62 (gsi-stock analysis): MBoot of one source
     * (U-Boot2019.04-g656d6b1d), one kernel build (5.15.167-android14-11-g6af14f615a75, #1 SMP PREEMPT Wed Aug 20
     * 13:52:29 HKT 2025, the binaries differ only in build id and the build-time module key, no module is signed), the
     * same dtb, the same 280 dtbo overlays (only renumbered, the mapping file of tvconfig and bootdata renumbered with
     * them), tvconfig, tvservice and bootdata file for file equal apart from that mapping, one directfb build stamp and
     * the PM51 signature, the TEE fit image equal apart from its signature.
     */
    static final String Z9X_CHAIN = "z9x mboot g656d6b1d + kernel 5.15.167-g6af14f615a75 (2025-08-20)";

    /**
     * A Z9X factory build known only as the other slot's set of a real unit (2026-11-13: a G0082 that took the
     * 6.15.58 OTA into slot b, the beta4 refusal). Its version number is nowhere in the static set, so it is named
     * by its build date. The same chain as 6.15.19 / 58 / 62 (gsi-stock analysis): tvconfig, tvservice
     * and bootdata file for file equal to a 6.15.58 unit apart from the renumbered dtbo_mapping.ini (the same 280
     * keys), libdirectfb (built 2025-10-21 06:40) and the PM51 signature; boot with the same kernel size, dtbo with
     * the same 280 overlays and size, MBoot with the 6.15.19 header. Its kernel is compared live as for every row
     * ({@link Kernel}). The unit's banners (2026-11-13): the same release, compiler and build second as the OTA kernels,
     * only "CST" where they say "HKT". It never runs as the stock vendor here, so its row refuses as a running stock.
     */
    static final String Z9X_FACTORY_251021 = "factory-2025-10-21";

    /**
     * The one switch of the G0148 real write. 2026-11-10: false until one live G0148 test (check and dry run
     * only). 2026-11-11: true for the public HB beta 1.0.10-beta9 before that test; the maintainer accepts the risk
     * (testers report problems). Every check of the install stays: model, stock version, stock product, the model's own
     * config folder, the image, the blobs from that stock, the plan id. The same switch opens the Lumen Installer's
     * install (its signed list) and is the computer installer's MODELS_CHECK_ONLY (installer_ps1_parity.py checks); the host
     * test pins the value, so a change is deliberate.
     */
    public static final boolean G0148_LIVE = true;

    /**
     * The table, the support matrix of gsi-stock analysis (2026-11-09, section 5) applied to THIS
     * image, which carries the 6.17.12 changes of the matrix (section 4): LumenProjector / HbBoot / LumenInfo accept the
     * vendor gmpf HAL hash 715affd0 only when ro.vendor.build.version.incremental is v6.17.12 (every call they send has
     * the same code and signature there), LumenProjector reads the feature.xml of the unit's own model and hides Boost,
     * user picture modes and colour temperature on the G0148, and the blobs allow-list derives the same audio policy
     * file from the 6.17.12 original (93a25325) as from the 6.16.24 one, so every row that may run keeps the set
     * hb-v61624-a. A LIVE row is the decision (the test pins the LIVE set). Product names: getprop of the G0130
     * 6.16.24 and G0148 6.17.12 dumps, xgimiconfig system.ini.
     */
    static final List<Row> TABLE = Collections.unmodifiableList(Arrays.asList(
            //   profile model    label                 stock      verdict          product              blobs set      note
            row("hb", "G0130", HB, "6.16.24", RevisionVerdict.LIVE, "Product_dapengse", "hb-v61624-a",
                    "the verified combination" + MATRIX),
            row("hb", "G0130", HB, "6.17.12", RevisionVerdict.LIVE, "Product_dapengse", "hb-v61624-a",
                    "the 6.17.12 changes are in this image (gmpf hash per firmware, second audio policy source); 2026-11-10" + MATRIX),
            row("hb", "G0130", HB, ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the G0130 is not supported (only 6.16.24 and 6.17.12; other versions only after a dump)" + MATRIX),
            row("hb", "G0148", HB + " (G0148)", "6.17.12", G0148_LIVE ? RevisionVerdict.LIVE : RevisionVerdict.DRY, "Product_dapengfhm", "hb-v61624-a",
                    G0148_LIVE ? "opened for the public beta before a live G0148 test (2026-11-11); the 6.17.12 changes as on the G0130" + MATRIX
                            : "check and dry run only: a real install only after one live G0148 test (Revisions.G0148_LIVE)" + MATRIX),
            row("hb", "G0148", HB + " (G0148)", "6.16.24", RevisionVerdict.REFUSE, null, null,
                    "a G0148 on 6.16.24 is cross-flashed (6.16.24 has no G0148 config): restore stock 6.17.12 first" + MATRIX),
            row("hb", "G0148", HB + " (G0148)", ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the G0148 is not supported (only 6.17.12 is planned)" + MATRIX),
            row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.LIVE, "Product_dapenghm", "hb-v61624-a",
                    "2026-12-01: the G0148 6.17.12 boot chain, super layout and vendor byte for byte (six stock reports), "
                    + "its own amplifier config read by the vendor; the 6.17.12 changes as on the G0148" + MATRIX),
            row("hb", "G0118", HB_FLAGSHIP, "6.16.24", RevisionVerdict.REFUSE, "Product_dapengse", null,
                    "a G0118 on 6.16.24 was never read: update it to its stock 6.17.12 first" + MATRIX),
            row("hb", "G0118", HB_FLAGSHIP, ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the G0118 is not supported (only 6.17.12)" + MATRIX),
            // the Z9X (G0082, horse_popular, MT9952): decision 2026-11-11, live on his unit on stock 6.15.58.
            // 6.15.62: everything this install reads or writes is byte-identical to 6.15.58 (full dump + official
            // FULL OTAs, gsi-stock analysis: super 4617928704 with 3 x 64 KiB metadata, group_oem_a/_b
            // 4613734400, _b empty, vbmeta key / chains / flags 0, boot ramdisk + recovery, dtbo overlays, the 9 blobs).
            // 6.15.19: plan and dry run only, no dump of that stock was checked against this path.
            // Product names: getprop of the 6.15.58 and 6.15.19 dumps (z9x-firmware-dump/info, v61519/info), 6.15.62 dump.
            // Marks and chain (gsi-stock analysis): the official FULL OTAs of 6.15.19, 6.15.58 and 6.15.62
            // and the 6.15.62 unit dump (factory packaging, same marks as its OTA).
            row("z9x", "G0082", Z9X, "6.15.58", RevisionVerdict.LIVE, "Product_dapeng", Z9X_BLOBS_SET,
                    "the maintainer's stock (decision 2026-11-11)" + Z9X_WHY, Z9X_CHAIN,
                    "boot", Z9X_FP + "02091218" + Z9X_FP_END, "dtbo", Z9X_FP + "02091218" + Z9X_FP_END, "mboot", "01.01.260209",
                    "tvconfig", "072ed0319327a3e3191a102aa19dcfeb65a10a70977087f0746ec7a742524432",
                    "tvservice", "b7e59dd721a3766617839e1bf6d73733dac2b919e379565684a1124395b67133",
                    "bootdata", "072ed0319327a3e3191a102aa19dcfeb65a10a70977087f0746ec7a742524432"),
            row("z9x", "G0082", Z9X, "6.15.62", RevisionVerdict.LIVE, "Product_dapeng", Z9X_BLOBS_SET,
                    "the same super layout, vbmeta, boot chain and codec files as 6.15.58 (design-notes/Z9X_V61562_DUMP.md)" + Z9X_WHY, Z9X_CHAIN,
                    "boot", Z9X_FP + "03251550" + Z9X_FP_END, "dtbo", Z9X_FP + "03251550" + Z9X_FP_END, "mboot", "01.01.260325",
                    "tvconfig", "b0724cc3fdc84f952c27aef3a07a39d40f077f633b95927e55561b672f9a085f",
                    "tvservice", "da682cc78858bd8f0d83b7a1d7361179d10199230ee77d145c6179eee2ece99d",
                    "bootdata", "b0724cc3fdc84f952c27aef3a07a39d40f077f633b95927e55561b672f9a085f"),
            row("z9x", "G0082", Z9X, "6.15.19", RevisionVerdict.DRY, "Product_dapeng", Z9X_BLOBS_SET,
                    "check and dry run only: no dump of stock 6.15.19 was checked against the install from a trial" + Z9X_WHY, Z9X_CHAIN,
                    "boot", Z9X_FP + "10140135" + Z9X_FP_END, "dtbo", Z9X_FP + "10140135" + Z9X_FP_END, "mboot", "01.01.251014",
                    "tvconfig", "8b621545f3188915c48cc8991083a661b46405f09dec4df21f4c672f967eec3a",
                    "tvservice", "d90544c05b3df24d22e1c817840ae6c811ec30b93810eb062ecda31a67666130",
                    "bootdata", "8b621545f3188915c48cc8991083a661b46405f09dec4df21f4c672f967eec3a"),
            row("z9x", "G0082", Z9X, Z9X_FACTORY_251021, RevisionVerdict.REFUSE, null, null,
                    "a factory build known only as the other slot's set of a unit, never a running stock here" + Z9X_WHY, Z9X_CHAIN,
                    "tvconfig", "2cc0ea761a62576a6bbe1b8f872745860ccb253a850424e91d8a78317a8a2f1a",
                    "tvservice", "1301217880f869b4f2cda0e14456bbe2ef7633473bcc938e1f9cb9305dc5f986",
                    "bootdata", "2cc0ea761a62576a6bbe1b8f872745860ccb253a850424e91d8a78317a8a2f1a"),
            row("z9x", "G0082", Z9X, ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the Z9X is not supported (only 6.15.58 and 6.15.62; 6.15.19 dry run)" + Z9X_WHY),
            // the X50 family (horse_popular, mt9681, the Z9X partition layout): 2026-11-13. 1.2.64: the full dump of
            // a G0111 on 1.2.64 (~/devices/g0111_mt9681/full_20261108_1335, DESIGN.md 4.1), the restore file XR04E V1.2.64
            // (= XR03E, header V_1.2.64 = the unit's upgrade_pkg_version). 1.2.54: the official FULL OTA only (the same
            // kernel, boot ramdisk, first stage and vendor init, gsi-stock analysis), no unit ever read.
            // Product names: xgimiconfig/<model>/system.ini ProductName (vendor libporting sets the property from it).
            row("x50", "G0111", X50, "1.2.64", RevisionVerdict.LIVE, "Product_dianapro", X50_BLOBS_SET,
                    "the full dump of a G0111 on 1.2.64 and the XR04E V1.2.64 restore file" + X50_WHY),
            row("x50", "G0111", X50, "1.2.54", RevisionVerdict.DRY, "Product_dianapro", X50_BLOBS_SET,
                    "check and dry run only: no X50 on 1.2.54 was read yet; the XGIMI update to 1.2.64 opens the install" + X50_WHY),
            row("x50", "G0111", X50, "1.3.38", RevisionVerdict.LIVE, "Product_dianapro", X50_BLOBS_SET,
                    "a G0111 on 1.3.38 read live in two trials (2026-11-21) and the official FULL OTA checked file by file" + X50_1338_WHY),
            row("x50", "G0111", X50, "1.2.66", RevisionVerdict.LIVE, "Product_dianapro", X50_BLOBS_SET,
                    "the official FULL OTA checked file by file against the 1.2.64 dump and a G0111 on it: the 1.2.64 layout, boot chain and blobs sources" + FW1266_WHY),
            row("x50", "G0111", X50, ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the X50 Ultra is not supported (only 1.2.64, 1.2.66 and 1.3.38; 1.2.54 dry run)" + X50_WHY),
            row("x50max", "G0100", X50MAX, "1.2.64", G0100_LIVE ? RevisionVerdict.LIVE : RevisionVerdict.DRY, "Product_dianamax", X50_BLOBS_SET,
                    G0100_LIVE ? "the X50 Ultra firmware build byte for byte, every layout fact read live (2026-11-13)" + X50_WHY
                            : "check and dry run only: a real install after a dump of a real Ultra Max (Revisions.G0100_LIVE)" + X50_WHY),
            row("x50max", "G0100", X50MAX, "1.2.54", RevisionVerdict.DRY, "Product_dianamax", X50_BLOBS_SET,
                    "check and dry run only: no X50 on 1.2.54 was read yet; the XGIMI update to 1.2.64 opens the install" + X50_WHY),
            row("x50max", "G0100", X50MAX, "1.3.38", G0100_LIVE ? RevisionVerdict.LIVE : RevisionVerdict.DRY, "Product_dianamax", X50_BLOBS_SET,
                    G0100_LIVE ? "the X50 Ultra firmware build byte for byte, a G0111 on 1.3.38 read live (2026-11-21)" + X50_1338_WHY
                            : "check and dry run only: a real install after a dump of a real Ultra Max (Revisions.G0100_LIVE)" + X50_1338_WHY),
            row("x50max", "G0100", X50MAX, "1.2.66", G0100_LIVE ? RevisionVerdict.LIVE : RevisionVerdict.DRY, "Product_dianamax", X50_BLOBS_SET,
                    G0100_LIVE ? "the X50 Ultra firmware build byte for byte (XR03E = XR04E), checked file by file against the 1.2.64 dump" + FW1266_WHY
                            : "check and dry run only: a real install after a dump of a real Ultra Max (Revisions.G0100_LIVE)" + FW1266_WHY),
            row("x50max", "G0100", X50MAX, ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the X50 Ultra Max is not supported (only 1.2.64, 1.2.66 and 1.3.38; 1.2.54 dry run)" + X50_WHY),
            // the XGIMI TITAN Noir Pro (H0062, Product_dianahypro), the overseas X50 Ultra on the same firmware line: the
            // official overseas FULL OTAs V1.2.54 and V1.2.99 checked file by file against the G0111 dump (gsi-stock analysis
            // the design notes: kernel and kernel config, boot ramdisk, fstab, boot HAL, super group, codec files equal;
            // gmpf V1.2.54 = the X50 1.2.54 table, V1.2.99 = the 1.2.64 table plus 20 appended methods). No unit was read:
            // check and dry run only there; 1.3.38 LIVE (2026-11-29, gsi-stock analysis) and 1.3.44 LIVE (the
            // same evidence plus a real unit, stock analysis), every other
            // version refused.
            row("titanpro", "H0062", TITAN, "1.2.99", RevisionVerdict.DRY, "Product_dianahypro", X50_BLOBS_SET,
                    "check and dry run only: no TITAN Noir Pro was read yet; the install opens after a real unit and the chosen wording" + TITAN_WHY),
            row("titanpro", "H0062", TITAN, "1.2.54", RevisionVerdict.DRY, "Product_dianahypro", X50_BLOBS_SET,
                    "check and dry run only: no TITAN Noir Pro was read yet; the install opens after a real unit and the chosen wording" + TITAN_WHY),
            row("titanpro", "H0062", TITAN, "1.3.38", RevisionVerdict.LIVE, "Product_dianahypro", X50_BLOBS_SET,
                    "opened 2026-11-29 without a unit dump: the official FULL OTA has the X50 v1.3.38 layout, blobs sources and H0062 folder" + TITAN_1338_WHY),
            row("titanpro", "H0062", TITAN, "1.3.44", RevisionVerdict.LIVE, "Product_dianahypro", X50_BLOBS_SET,
                    "the official FULL OTA of 2026-12-04 and a rooted stock dump of a TITAN Noir Max on it: the 1.3.38 layout, boot chain rules and H0062 folder, its own eye pair" +
                            TITAN_1344_WHY),
            row("titanpro", "H0062", TITAN, ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the TITAN Noir Pro is not supported (only 1.3.38 and 1.3.44; 1.2.99 and 1.2.54 check and dry run)" + TITAN_WHY),
            // the XGIMI TITAN Noir Max (H0063, Product_dianahymax), the overseas X50 Ultra Max: the same two overseas OTAs
            // (XR03EOS is its own update name, the build carries both models), the same checks; 1.3.38 LIVE as the Pro
            row("titanmax", "H0063", TITAN_MAX, "1.2.99", RevisionVerdict.DRY, "Product_dianahymax", X50_BLOBS_SET,
                    "check and dry run only: no TITAN Noir Max was read yet; the install opens after a real unit and the chosen wording" + TITAN_WHY),
            row("titanmax", "H0063", TITAN_MAX, "1.2.54", RevisionVerdict.DRY, "Product_dianahymax", X50_BLOBS_SET,
                    "check and dry run only: no TITAN Noir Max was read yet; the install opens after a real unit and the chosen wording" + TITAN_WHY),
            row("titanmax", "H0063", TITAN_MAX, "1.3.38", RevisionVerdict.LIVE, "Product_dianahymax", X50_BLOBS_SET,
                    "opened 2026-11-29 without a unit dump: the official FULL OTA has the X50 v1.3.38 layout, blobs sources and H0063 folder" + TITAN_1338_WHY),
            row("titanmax", "H0063", TITAN_MAX, "1.3.44", RevisionVerdict.LIVE, "Product_dianahymax", X50_BLOBS_SET,
                    "the official FULL OTA of 2026-12-04 and a rooted stock dump of a TITAN Noir Max on it: the 1.3.38 layout, boot chain rules and H0063 folder, its own eye pair" +
                            TITAN_1344_WHY),
            row("titanmax", "H0063", TITAN_MAX, ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the TITAN Noir Max is not supported (only 1.3.38 and 1.3.44; 1.2.99 and 1.2.54 check and dry run)" + TITAN_WHY),
            // the XGIMI TITAN Noir (H0061, Product_dianahy): the same two overseas OTAs carry its config folder (its update
            // name XR06EOS is the same file on the XGIMI server), feature.xml and settings tree of the Pro; 1.3.38 LIVE as the Pro
            row("titannoir", "H0061", TITAN_NOIR, "1.2.99", RevisionVerdict.DRY, "Product_dianahy", X50_BLOBS_SET,
                    "check and dry run only: no TITAN Noir was read yet; the install opens after a real unit and the chosen wording" + TITAN_NOIR_WHY),
            row("titannoir", "H0061", TITAN_NOIR, "1.2.54", RevisionVerdict.DRY, "Product_dianahy", X50_BLOBS_SET,
                    "check and dry run only: no TITAN Noir was read yet; the install opens after a real unit and the chosen wording" + TITAN_NOIR_WHY),
            row("titannoir", "H0061", TITAN_NOIR, "1.3.38", RevisionVerdict.LIVE, "Product_dianahy", X50_BLOBS_SET,
                    "opened 2026-11-29 without a unit dump: the official FULL OTA has the X50 v1.3.38 layout, blobs sources and H0061 folder" + TITAN_1338_WHY),
            row("titannoir", "H0061", TITAN_NOIR, "1.3.44", RevisionVerdict.LIVE, "Product_dianahy", X50_BLOBS_SET,
                    "the official FULL OTA of 2026-12-04 and a rooted stock dump of a TITAN Noir Max on it: the 1.3.38 layout, boot chain rules and H0061 folder, its own eye pair" +
                            TITAN_1344_WHY),
            row("titannoir", "H0061", TITAN_NOIR, ANY, RevisionVerdict.REFUSE, null, null,
                    "this stock firmware of the TITAN Noir is not supported (only 1.3.38 and 1.3.44; 1.2.99 and 1.2.54 check and dry run)" + TITAN_NOIR_WHY),
            // 2026-12-16 ("allow installation on ALL RS models, we have enough information"): every RS model LIVE on
            // each stock version its image takes (devices/<code>/model.toml vendor_firmware, the restore file of each
            // version on XGIMI's server), every other version refused. One profile per model (Profile.HIDL_IMAGES,
            // Profile.ARM32_IMAGES), the profile id its codename. Products: the stock facts of each model (system.ini
            // ProductName; G0171 read live 2026-12-16). Each image carries the allow-list made for its own stock (blobs set
            // any: the list's sha256 rows refuse every other file).
            row("g0063", "G0063", "XGIMI RS 20 Plus", "1.6.52", RevisionVerdict.LIVE, "Product_athena", null, OWN_LIVE + HIDL_WHY),
            row("g0063", "G0063", "XGIMI RS 20 Plus", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.52)" + HIDL_WHY),
            row("g0067", "G0067", "XGIMI RS 20 Ultra", "1.6.52", RevisionVerdict.LIVE, "Product_athenaultra", null, OWN_LIVE + HIDL_WHY),
            row("g0067", "G0067", "XGIMI RS 20 Ultra", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.52)" + HIDL_WHY),
            row("g0077", "G0077", "XGIMI RS 20 Pro Master", "1.6.52", RevisionVerdict.LIVE, "Product_athenapromaster", null, OWN_LIVE + HIDL_WHY),
            row("g0077", "G0077", "XGIMI RS 20 Pro Master", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.52)" + HIDL_WHY),
            row("g0078", "G0078", "XGIMI RS 20 Ultra Master", "1.6.52", RevisionVerdict.LIVE, "Product_athenaultramax", null, OWN_LIVE + HIDL_WHY),
            row("g0078", "G0078", "XGIMI RS 20 Ultra Master", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.52)" + HIDL_WHY),
            row("g0079", "G0079", "XGIMI RS 20 Plus Highlight", "1.6.52", RevisionVerdict.LIVE, "Product_athenasupreme", null, OWN_LIVE + HIDL_WHY),
            row("g0079", "G0079", "XGIMI RS 20 Plus Highlight", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.52)" + HIDL_WHY),
            row("g0086", "G0086", "XGIMI RS 20 Plus New", "1.6.50", RevisionVerdict.LIVE, "Product_athenamaster", null, OWN_LIVE + HIDL_WHY),
            row("g0086", "G0086", "XGIMI RS 20 Plus New", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.50)" + HIDL_WHY),
            row("g0087", "G0087", "XGIMI RS 20", "1.6.55", RevisionVerdict.LIVE, "Product_athenayouth", null, OWN_LIVE + HIDL_WHY),
            row("g0087", "G0087", "XGIMI RS 20", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.55)" + HIDL_WHY),
            row("g0088", "G0088", "XGIMI RS 20 Pro", "1.6.50", RevisionVerdict.LIVE, "Product_athenamasterhl", null, OWN_LIVE + HIDL_WHY),
            row("g0088", "G0088", "XGIMI RS 20 Pro", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.50)" + HIDL_WHY),
            row("g0089", "G0089", "XGIMI RS 20 Pro Max Highlight", "1.6.50", RevisionVerdict.LIVE, "Product_athenapromasterhl", null, OWN_LIVE + HIDL_WHY),
            row("g0089", "G0089", "XGIMI RS 20 Pro Max Highlight", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.50)" + HIDL_WHY),
            row("g0070", "G0070", "XGIMI T10", "1.6.3", RevisionVerdict.LIVE, "Product_xwgnjy", null, OWN_LIVE + HIDL_WHY),
            row("g0070", "G0070", "XGIMI T10", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.6.3)" + HIDL_WHY),
            row("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship", "1.1.42", RevisionVerdict.LIVE, "Product_athena35ultramax", null, OWN_LIVE + ARM32_WHY),
            row("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship", "1.1.78", RevisionVerdict.LIVE, "Product_athena35ultramax", null, OWN_LIVE + ARM32_WHY),
            row("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship", "1.1.66", RevisionVerdict.LIVE, "Product_athena35ultramax", null, OWN_LIVE + ARM32_WHY),
            row("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.1.42, 1.1.78, 1.1.66)" + ARM32_WHY),
            row("g0169", "G0169", "XGIMI RS30 Ultra Flagship", "1.2.11", RevisionVerdict.LIVE, "Product_athena35ultrafs", null, OWN_LIVE + ARM32_WHY),
            row("g0169", "G0169", "XGIMI RS30 Ultra Flagship", "1.1.78", RevisionVerdict.LIVE, "Product_athena35ultrafs", null, OWN_LIVE + ARM32_WHY),
            row("g0169", "G0169", "XGIMI RS30 Ultra Flagship", "1.1.66", RevisionVerdict.LIVE, "Product_athena35ultrafs", null, OWN_LIVE + ARM32_WHY),
            row("g0169", "G0169", "XGIMI RS30 Ultra Flagship", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.2.11, 1.1.78, 1.1.66)" + ARM32_WHY),
            row("g0171", "G0171", "XGIMI RS30 Pro Flagship", "1.2.11", RevisionVerdict.LIVE, "Product_athena35profs", null, OWN_LIVE + ARM32_WHY),
            row("g0171", "G0171", "XGIMI RS30 Pro Flagship", "1.1.78", RevisionVerdict.LIVE, "Product_athena35profs", null, OWN_LIVE + ARM32_WHY),
            row("g0171", "G0171", "XGIMI RS30 Pro Flagship", "1.1.66", RevisionVerdict.LIVE, "Product_athena35profs", null, OWN_LIVE + ARM32_WHY),
            row("g0171", "G0171", "XGIMI RS30 Pro Flagship", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.2.11, 1.1.78, 1.1.66)" + ARM32_WHY),
            row("g0168", "G0168", "XGIMI RS30 Pro Highlight", "1.2.5", RevisionVerdict.LIVE, "Product_athena35pro", null, OWN_LIVE + ARM32_WHY),
            row("g0168", "G0168", "XGIMI RS30 Pro Highlight", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.2.5)" + ARM32_WHY),
            row("g0170", "G0170", "XGIMI RS30 Ultra Highlight", "1.2.5", RevisionVerdict.LIVE, "Product_athena35ultrahl", null, OWN_LIVE + ARM32_WHY),
            row("g0170", "G0170", "XGIMI RS30 Ultra Highlight", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.2.5)" + ARM32_WHY),
            row("g0114", "G0114", "XGIMI RS30 Ultra", "1.2.27", RevisionVerdict.LIVE, "Product_athena3ultra", null, OWN_LIVE + ARM32_WHY),
            row("g0114", "G0114", "XGIMI RS30 Ultra", "1.1.47", RevisionVerdict.LIVE, "Product_athena3ultra", null, OWN_LIVE + ARM32_WHY),
            row("g0114", "G0114", "XGIMI RS30 Ultra", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.2.27, 1.1.47)" + ARM32_WHY),
            row("g0115", "G0115", "XGIMI RS30 Ultra Max", "1.2.27", RevisionVerdict.LIVE, "Product_athena3ultramax", null, OWN_LIVE + ARM32_WHY),
            row("g0115", "G0115", "XGIMI RS30 Ultra Max", "1.1.47", RevisionVerdict.LIVE, "Product_athena3ultramax", null, OWN_LIVE + ARM32_WHY),
            row("g0115", "G0115", "XGIMI RS30 Ultra Max", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.2.27, 1.1.47)" + ARM32_WHY),
            row("g0124", "G0124", "XGIMI RS30 Pro Max", "1.2.27", RevisionVerdict.LIVE, "Product_athena3promax", null, OWN_LIVE + ARM32_WHY),
            row("g0124", "G0124", "XGIMI RS30 Pro Max", "1.1.47", RevisionVerdict.LIVE, "Product_athena3promax", null, OWN_LIVE + ARM32_WHY),
            row("g0124", "G0124", "XGIMI RS30 Pro Max", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.2.27, 1.1.47)" + ARM32_WHY),
            row("g0125", "G0125", "XGIMI RS30 Pro", "1.2.27", RevisionVerdict.LIVE, "Product_athena3pro", null, OWN_LIVE + ARM32_WHY),
            row("g0125", "G0125", "XGIMI RS30 Pro", "1.1.47", RevisionVerdict.LIVE, "Product_athena3pro", null, OWN_LIVE + ARM32_WHY),
            row("g0125", "G0125", "XGIMI RS30 Pro", ANY, RevisionVerdict.REFUSE, null, null, OWN_REFUSE + "1.2.27, 1.1.47)" + ARM32_WHY)));

    /** the rows the lookups read: {@link #TABLE}; the host tests swap in their own rows (REFUSE, quirks) */
    static List<Row> rows = TABLE;

    /** the profile is gated by this table (row by row) */
    public static boolean has(String profile) {
        for (Row r : rows) if (r.profile.equals(profile)) return true;
        return false;
    }

    /** the model codes of a profile, in table order */
    public static List<String> models(String profile) {
        LinkedHashSet<String> s = new LinkedHashSet<>();
        for (Row r : rows) if (r.profile.equals(profile)) s.add(r.model);
        return new ArrayList<>(s);
    }

    /** the exact row of (model, version), else the model's ANY row, else null (model not in the table) */
    public static Row lookup(String profile, String model, String version) {
        String v = normalize(version);
        Row any = null;
        for (Row r : rows) {
            if (!r.profile.equals(profile) || !r.model.equals(model)) continue;
            if (!v.isEmpty() && r.version.equals(v)) return r;
            if (!ANY.equals(r.version) && r.version.equals(version)) return r;   // a build named by its date
            if (ANY.equals(r.version)) any = r;
        }
        return any;
    }

    /** the stock versions with a LIVE row for this model code ("1.2.64" each), in table order */
    public static List<String> liveVersions(String model) {
        List<String> out = new ArrayList<>();
        for (Row r : rows) if (r.model.equals(model) && r.verdict == RevisionVerdict.LIVE) out.add(r.version);
        return out;
    }

    /** the version of the row of (profile, model) whose mark of {@code part} is {@code value}, else null */
    public static String versionOf(String profile, String model, String part, String value) {
        if (value == null) return null;
        for (Row r : rows)
            if (r.profile.equals(profile) && r.model.equals(model) && value.equals(r.marks.get(part))) return r.version;
        return null;
    }

    /** the (model, version) pairs with a LIVE row, "G0130 6.17.12" each */
    public static List<String> live(String profile) {
        List<String> out = new ArrayList<>();
        for (Row r : rows) if (r.profile.equals(profile) && r.verdict == RevisionVerdict.LIVE) out.add(r.model + " " + r.version);
        return out;
    }

    /** "v6.16.24" / "V6.16.24 " / "6.16.24" -> "6.16.24"; anything that is not digits and dots -> "" */
    public static String normalize(String v) {
        if (v == null) return "";
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        return s.matches("[0-9]+(\\.[0-9]+)+") ? s : "";
    }

    private static final Pattern FP_VERSION = Pattern.compile("/[vV]([0-9]+(?:\\.[0-9]+)+):");

    /** the stock firmware version of the running vendor (see the class comment), "" when unknown */
    public static String stockVersion(Device d) {
        String v = normalize(d.prop("ro.vendor.build.version.incremental"));
        if (!v.isEmpty()) return v;
        Matcher m = FP_VERSION.matcher(d.prop("ro.vendor.build.fingerprint"));
        return m.find() ? m.group(1) : "";
    }

    private Revisions() {}
}
