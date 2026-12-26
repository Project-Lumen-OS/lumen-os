// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stock builds that are known by what their static partitions say about themselves. After an update of the stock the other slot
 * keeps the older build, and it may stay there when it is one of these and shares the boot chain of the running one
 * ({@link SlotSet}). Whether Lumen OS may be installed on a stock version is another question: {@link Revisions}.
 *
 * <p>The values are of the official FULL OTAs 6.15.19, 6.15.58 and 6.15.62 and of a unit dump of 6.15.62 (factory packaging,
 * the same marks as its OTA). A model without a build here keeps the rule that the running slot is copied.
 */
final class StockBuilds {
    private StockBuilds() {}

    static final class Build {
        final String profile, model, version;
        /** builds with the same value have the same MBoot source, kernel build, device tree and firmware data, so the static set of one boots with the vendor of another */
        final String chain;
        /** what each static partition of this build says about itself ({@link Profile#marks}): part -> value */
        final Map<String, String> marks;

        Build(String profile, String model, String version, String chain, Map<String, String> marks) {
            this.profile = profile; this.model = model; this.version = version; this.chain = chain;
            this.marks = Collections.unmodifiableMap(marks);
        }

        @Override public String toString() { return model + " " + version; }
    }

    /** marks: part, value, part, value, ... */
    private static Build build(String profile, String model, String version, String chain, String... marks) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < marks.length; i += 2) m.put(marks[i], marks[i + 1]);
        return new Build(profile, model, version, chain, m);
    }

    /** the build fingerprint of a Z9X stock boot and dtbo image (AVB footer property), around its build stamp */
    static final String FP = "MediaTek/mt5877_an64_db/mt5877:14/UQ1A.240105.004.A1/xgimi", FP_END = ":user/test-keys";
    /**
     * The boot chain of Z9X stock 6.15.19, 6.15.58 and 6.15.62 (stock analysis): MBoot of one source
     * (U-Boot2019.04-g656d6b1d), one kernel build (5.15.167-android14-11-g6af14f615a75, #1 SMP PREEMPT Wed Aug 20
     * 13:52:29 HKT 2025, the binaries differ only in build id and the build-time module key, no module is signed), the
     * same dtb, the same 280 dtbo overlays (only renumbered, the mapping file of tvconfig and bootdata renumbered with
     * them), tvconfig, tvservice and bootdata file for file equal apart from that mapping, one directfb build stamp and
     * the PM51 signature, the TEE fit image equal apart from its signature.
     */
    static final String CHAIN = "z9x mboot g656d6b1d + kernel 5.15.167-g6af14f615a75 (2025-08-20)";

    /**
     * A Z9X factory build known only as the other slot's set of a real unit (2026-11-13: a G0082 that took the
     * 6.15.58 OTA into slot b, the beta4 refusal). Its version number is nowhere in the static set, so it is named
     * by its build date. The same chain as 6.15.19 / 58 / 62 (stock analysis): tvconfig, tvservice
     * and bootdata file for file equal to a 6.15.58 unit apart from the renumbered dtbo_mapping.ini (the same 280
     * keys), libdirectfb (built 2025-10-21 06:40) and the PM51 signature; boot with the same kernel size, dtbo with
     * the same 280 overlays and size, MBoot with the 6.15.19 header. Its kernel is compared live as for every row
     * ({@link Kernel}). The unit's banners (2026-11-13): the same release, compiler and build second as the OTA kernels,
     * only "CST" where they say "HKT". It is no stock version that a vendor reports, so nobody can install on it.
     */
    static final String FACTORY_251021 = "factory-2025-10-21";

    static final List<Build> TABLE = Collections.unmodifiableList(Arrays.asList(
            build("z9x", "G0082", "6.15.58", CHAIN,
                    "boot", FP + "02091218" + FP_END, "dtbo", FP + "02091218" + FP_END, "mboot", "01.01.260209",
                    "tvconfig", "072ed0319327a3e3191a102aa19dcfeb65a10a70977087f0746ec7a742524432",
                    "tvservice", "b7e59dd721a3766617839e1bf6d73733dac2b919e379565684a1124395b67133",
                    "bootdata", "072ed0319327a3e3191a102aa19dcfeb65a10a70977087f0746ec7a742524432"),
            build("z9x", "G0082", "6.15.62", CHAIN,
                    "boot", FP + "03251550" + FP_END, "dtbo", FP + "03251550" + FP_END, "mboot", "01.01.260325",
                    "tvconfig", "b0724cc3fdc84f952c27aef3a07a39d40f077f633b95927e55561b672f9a085f",
                    "tvservice", "da682cc78858bd8f0d83b7a1d7361179d10199230ee77d145c6179eee2ece99d",
                    "bootdata", "b0724cc3fdc84f952c27aef3a07a39d40f077f633b95927e55561b672f9a085f"),
            build("z9x", "G0082", "6.15.19", CHAIN,
                    "boot", FP + "10140135" + FP_END, "dtbo", FP + "10140135" + FP_END, "mboot", "01.01.251014",
                    "tvconfig", "8b621545f3188915c48cc8991083a661b46405f09dec4df21f4c672f967eec3a",
                    "tvservice", "d90544c05b3df24d22e1c817840ae6c811ec30b93810eb062ecda31a67666130",
                    "bootdata", "8b621545f3188915c48cc8991083a661b46405f09dec4df21f4c672f967eec3a"),
            build("z9x", "G0082", FACTORY_251021, CHAIN,
                    "tvconfig", "2cc0ea761a62576a6bbe1b8f872745860ccb253a850424e91d8a78317a8a2f1a",
                    "tvservice", "1301217880f869b4f2cda0e14456bbe2ef7633473bcc938e1f9cb9305dc5f986",
                    "bootdata", "2cc0ea761a62576a6bbe1b8f872745860ccb253a850424e91d8a78317a8a2f1a")));

    /** the builds the lookups read: {@link #TABLE}; the host tests swap in their own */
    static List<Build> builds = TABLE;

    /** the build of (profile, model) with this version or name, null when it is not known */
    static Build of(String profile, String model, String version) {
        for (Build b : builds) if (b.profile.equals(profile) && b.model.equals(model) && b.version.equals(version)) return b;
        return null;
    }

    /** the version of the build of (profile, model) whose mark of {@code part} is {@code value}, else null */
    static String versionOf(String profile, String model, String part, String value) {
        if (value == null) return null;
        for (Build b : builds)
            if (b.profile.equals(profile) && b.model.equals(model) && value.equals(b.marks.get(part))) return b.version;
        return null;
    }
}
