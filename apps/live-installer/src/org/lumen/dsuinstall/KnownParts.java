// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The second way to name the stock build of a static per-slot partition ({@link SlotPart#identify}): the sha256 of
 * the partition's bytes as the official images and real units have them, per model. A row from an official FULL OTA
 * holds the image update_engine writes, so it names the first {@code bytes} bytes of the partition (MBoot's image is
 * shorter than its partition, the rest is not the image's). A row from a dump of a real unit holds the whole
 * partition. The format readers of the marks come first; these rows name what they cannot (another packaging, a
 * reader that refuses the bytes).
 *
 * To add a unit: run tools/devices/diag/slot_parts.sh on it, or take the PART lines of the installer's report, and
 * add one row per partition whose build is known (from its marks, or the stock version the unit ran when that slot
 * was written). Rows of one model live together; a new model is a new block.
 */
final class KnownParts {
    private KnownParts() {}

    static final class Row {
        final String profile, model, part, sha256, version, source;
        final long bytes;

        Row(String profile, String model, String part, long bytes, String sha256, String version, String source) {
            this.profile = profile; this.model = model; this.part = part; this.bytes = bytes; this.sha256 = sha256;
            this.version = version; this.source = source;
        }

        @Override public String toString() { return model + " " + part + " " + bytes + " " + sha256.substring(0, 12) + " " + version; }
    }

    static Row row(String profile, String model, String part, long bytes, String sha256, String version, String source) {
        return new Row(profile, model, part, bytes, sha256, version, source);
    }

    private static final String F = Revisions.Z9X_FACTORY_251021;

    static final String OTA = "official FULL OTA", DUMP_62 = "6.15.62 unit dump (factory, slot a)",
            UNIT_58 = "6.15.58 unit (factory, both slots, 2026-11-13)",
            UNIT_A251021 = "slot a of a unit on 6.15.58 by OTA (factory set, 2026-11-13)",
            UNIT_B58 = "slot b of a unit on 6.15.58 by OTA (2026-11-13, its mark read live)";

    static final List<Row> TABLE = Collections.unmodifiableList(Arrays.asList(
            // ---- Z9X G0082: the official FULL OTAs XGIMI_HORSEPOPULAR_XR03D_FULL_V6.15.{19,58,62}
            row("z9x", "G0082", "boot", 78643200, "be9842b1ce84ba71d712d373d9fe22c63d6ea3027280d1f924f6c5ccb22d2ec3", "6.15.19", OTA),
            row("z9x", "G0082", "dtbo", 8388608, "591be2653ef9cd937a338f9133d46d4fa4355eb7e737c92362ea31b26d323353", "6.15.19", OTA),
            row("z9x", "G0082", "mboot", 7180288, "a8f0702a6d2ed1f6104e60d8ec5bcfcfe5c2d1a11ec652d11aa01a3d7571f7ec", "6.15.19", OTA),
            row("z9x", "G0082", "tvconfig", 167772160, "7d70f3fbf1c55c1349b37ac8fbe5c5b9c3881791af1b0ddb81295c04f4f63f33", "6.15.19", OTA),
            row("z9x", "G0082", "tvservice", 188743680, "57aa13bf3be195b7588a4d149854f8363b23f498cde7aa7c91aef1d081d6b144", "6.15.19", OTA),
            row("z9x", "G0082", "bootdata", 41943040, "928ae623484156a065064155c6c696f9334735bdb6f63694c32f0fb9a803a9e5", "6.15.19", OTA),
            row("z9x", "G0082", "boot", 78643200, "2325b89249b3a76a51dfbf1b97248fdc6b2e8d9413f93e54c58ca0695c42e8de", "6.15.58", OTA),
            row("z9x", "G0082", "dtbo", 8388608, "a8761c59ad9f79cccf14e3620c7f12abfabbc3c940395729389ea1d2ccf425c4", "6.15.58", OTA),
            row("z9x", "G0082", "mboot", 7188480, "fc5be1d35975d754f89df4c262b8813679a9f2faab4e7e4013f0e24d1c4467bd", "6.15.58", OTA),
            row("z9x", "G0082", "tvconfig", 167772160, "ce58fca8171f9b12771cdf1c0fe728c5f66c50bab111290feee3ff3c269c15e9", "6.15.58", OTA),
            row("z9x", "G0082", "tvservice", 188743680, "b6cf07d70eac030fdf926ec073ca7637ad782c7fec614e91155c225fd21a3816", "6.15.58", OTA),
            row("z9x", "G0082", "bootdata", 41943040, "da399184eb9483d4aa8b11656af2ad6a89baefcbc5a60f6ee5b9621d25a7d625", "6.15.58", OTA),
            row("z9x", "G0082", "boot", 78643200, "969a6b49baca773d85da0c61e2255db7e9d727ef73dd6363f3e8e8abfa32d9c6", "6.15.62", OTA),
            row("z9x", "G0082", "dtbo", 8388608, "785ad33aa95b52edcb0d123894bd90eeaa7e1d05f391c6460123b4fa55f0a18c", "6.15.62", OTA),
            row("z9x", "G0082", "mboot", 7188480, "90a523695b19545b5cf65baafd3be818be781257468f84e00f72ec80df934100", "6.15.62", OTA),
            row("z9x", "G0082", "tvconfig", 167772160, "be2ac255117632e1105a5fecab8b8f0277202b7ea8e4bbb614b3a1347a616638", "6.15.62", OTA),
            row("z9x", "G0082", "tvservice", 188743680, "227d302d4f2b0cb53da1f38aa19571596e5cf750ce308ad0512ff67994404641", "6.15.62", OTA),
            row("z9x", "G0082", "bootdata", 41943040, "dd71a508e6d0181da830375a6bad58236878553f6d5c4b9db9f2150b9fd2f4ea", "6.15.62", OTA),
            // ---- Z9X G0082: real units (whole partitions)
            row("z9x", "G0082", "boot", 78643200, "7c6536e4848076bffadd405a1afff1906f61eb85acaa9e368654b587e631849d", "6.15.62", DUMP_62),
            row("z9x", "G0082", "dtbo", 8388608, "db1b65e4d98e776f79329812c6093b4b5325268d1cf60284bfef3cb0e4ae59da", "6.15.62", DUMP_62),
            row("z9x", "G0082", "mboot", 10485760, "507d23e347fc8a618287e94ef2c5b1928a752f6ca5eba855e2032012e79716d4", "6.15.62", DUMP_62),
            row("z9x", "G0082", "tvconfig", 167772160, "940e340908c21fb941458c248f444c3bc116c4261007ea7582217110508ec418", "6.15.62", DUMP_62),
            row("z9x", "G0082", "tvservice", 188743680, "93fe4deffd82407567db8fdd6fd5ec20eb775e985dace41a9d563578a09c019b", "6.15.62", DUMP_62),
            row("z9x", "G0082", "bootdata", 41943040, "b4456d2a6489e3f89599340abfb380e9624381dc3df4babdc65a4d4d586cd195", "6.15.62", DUMP_62),
            row("z9x", "G0082", "boot", 78643200, "7bc56d9dae2c5970a7ed3b312520e80b5af93379aa277acfd78eefe826653911", "6.15.58", UNIT_58),
            row("z9x", "G0082", "dtbo", 8388608, "2ce4ab67cb81be7ca7068253178ae85cd0de7cabfe6b9e7a41bdfa5faf61bb09", "6.15.58", UNIT_58),
            row("z9x", "G0082", "mboot", 10485760, "0a067c7019fc3cfcd559c34bd16a4b1891321506c931b1ed27b0a245ac9efa97", "6.15.58", UNIT_58),
            row("z9x", "G0082", "tvconfig", 167772160, "2711df1e3c960e6846dd4b4854d03dab30f774a2c9fb82145aef0996970a35e1", "6.15.58", UNIT_58),
            row("z9x", "G0082", "tvservice", 188743680, "ed2d46fe6f962b94e8bb8ad8039f0d6e76daf2d46c6787d385c49d5b3adb5671", "6.15.58", UNIT_58),
            row("z9x", "G0082", "bootdata", 41943040, "bdfa0e7b2882cbce705a23c125d52e4ffadb1b033b213b2ff01a4ba2ff479994", "6.15.58", UNIT_58),
            row("z9x", "G0082", "boot", 78643200, "f32dc71eee25a1fb1f7f9dfd3dc4c52fa1d65dd9909135d970b2c8a8341f3fd1", F, UNIT_A251021),
            row("z9x", "G0082", "dtbo", 8388608, "71b17a51e6eb62a0774ea73322692966795a4429a1a41803f65dad930474fbfc", F, UNIT_A251021),
            row("z9x", "G0082", "mboot", 10485760, "0d2d5380296a33716484d1b43d213d9a2affb06d97ef0b713a339118b98e4dc2", F, UNIT_A251021),
            row("z9x", "G0082", "tvconfig", 167772160, "d7876907fd1770a06e1fee5bde2d78fa2f20ec2732935e7862f65969018ec348", F, UNIT_A251021),
            row("z9x", "G0082", "tvservice", 188743680, "2edff8533b2afab48fa33b6895db7d8bc55e4277a58df95d6af375ecc380e8ba", F, UNIT_A251021),
            row("z9x", "G0082", "bootdata", 41943040, "71de76b59fcb59ffd31a183c1135f8ca1aa1398952dbd5aa98617297ecedb690", F, UNIT_A251021),
            row("z9x", "G0082", "mboot", 10485760, "bdb7552e746b59ed0f7ccd57cb4e6784635e43f8ce2793c29a2560783700a16f", "6.15.58", UNIT_B58)));

    /** the rows the lookups read: {@link #TABLE}; the host tests swap in their own */
    static List<Row> rows = TABLE;

    /** the image lengths shorter than a partition of {@code size} bytes that rows of this part name (sha256 of a prefix) */
    static TreeSet<Long> cuts(String profile, String model, String part, long size) {
        TreeSet<Long> out = new TreeSet<>();
        for (Row r : rows)
            if (r.profile.equals(profile) && r.model.equals(model) && r.part.equals(part) && r.bytes > 0 && r.bytes < size) out.add(r.bytes);
        return out;
    }

    /**
     * The row naming this partition: its whole sha256 when the row is as long as the partition, the sha256 of its
     * first row.bytes bytes ({@code prefix}, by length) when the row is shorter; null when no row of the model does.
     */
    static Row find(String profile, String model, String part, long size, String sha256, Map<Long, String> prefix) {
        for (Row r : rows) {
            if (!r.profile.equals(profile) || !r.model.equals(model) || !r.part.equals(part)) continue;
            String have = r.bytes == size ? sha256 : r.bytes < size ? prefix.get(r.bytes) : null;
            if (r.sha256.equals(have)) return r;
        }
        return null;
    }
}
