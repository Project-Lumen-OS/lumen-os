// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Which package a projector takes: the small one only on exactly the build that it was made from, else the whole system,
 * and what the end of an install with a code of update_engine means. The whole way: UpdateServiceTest.
 */
public final class DeltaTest {
    static final String B4 = "lumen-1.1.0-beta4-20261124anp", B5 = "lumen-1.1.0-beta5-20261126anp";
    static final int VC4 = 1010004, VC5 = 1010005;
    static final String SHA_FULL = rep('a'), SHA_INC = rep('b'), SHA_OLD = rep('c'), SHA_BAD = rep('d');

    static String rep(char c) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 64; i++) b.append(c);
        return b.toString();
    }

    static String pkg(String type, String sha, String extra) {
        String u = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x-1.1.0-beta7/" + sha.charAt(0);
        return "{\"type\":\"" + type + "\",\"url\":\"" + u + ".zip\",\"size\":1000,\"sha256\":\"" + sha + "\","
                + "\"payload_offset\":41,\"payload_size\":900,\"metadata_url\":\"" + u + ".bin\",\"metadata_size\":30,"
                + "\"payload_properties\":[\"FILE_SIZE=900\"]" + extra + "}";
    }

    static String full() { return pkg("full", SHA_FULL, ""); }

    static String inc(String sha, String from, int vc) {
        return pkg("delta", sha, ",\"from_build_id\":\"" + from + "\",\"from_version\":\"1.1.0-beta4\""
                + (vc != 0 ? ",\"from_version_code\":" + vc : ""));
    }

    static UpdateManifest manifest(String packages, String incremental) throws Exception {
        return new UpdateManifest("{\"schema\":1,\"device\":\"z9x\",\"channel\":\"public-beta\",\"version\":\"1.1.0-beta7\","
                + "\"version_code\":1010007,\"build_id\":\"lumen-1.1.0-beta7-20261126anp\",\"packages\":[" + packages + "]"
                + (incremental == null ? "" : ",\"incremental\":[" + incremental + "]") + "}");
    }

    static String type(UpdateManifest.Pkg p) {
        return p == null ? "null" : p.isDelta() ? "delta:" + p.sha256.charAt(0) : "full";
    }

    static final Set<String> NONE = Collections.emptySet();

    @Test
    void choice() throws Exception {
        UpdateManifest m = manifest(inc(SHA_OLD, B5, 0) + "," + full(), inc(SHA_INC, B4, VC4));
        assertWithMessage("incremental parsed").that(m.incremental.size() == 1 && m.incremental.get(0).fromVersionCode == VC4
                && m.incremental.get(0).fromVersion.equals("1.1.0-beta4")).isTrue();
        assertWithMessage("source build takes its delta").that(type(DeltaRule.choose(m, B4, VC4, false, NONE)).equals("delta:b")).isTrue();
        assertWithMessage("same build id, other version code: full").that(type(DeltaRule.choose(m, B4, VC5, false, NONE)).equals("full")).isTrue();
        assertWithMessage("1.0.9 form delta in packages (no version code): taken")
                .that(type(DeltaRule.choose(m, B5, VC5, false, NONE)).equals("delta:c")).isTrue();
        assertWithMessage("unknown build: full").that(type(DeltaRule.choose(m, "lumen-1.1.0-beta3-x", VC4, false, NONE)).equals("full")).isTrue();
        assertWithMessage("no build id: full").that(type(DeltaRule.choose(m, "", VC4, false, NONE)).equals("full")).isTrue();
        UpdateManifest anon = manifest(pkg("delta", SHA_OLD, "") + "," + full(), null);
        assertWithMessage("delta without a source, unit without a build id: full")
                .that(type(DeltaRule.choose(anon, "", 0, false, NONE)).equals("full")).isTrue();
        assertWithMessage("USB stick: always full").that(type(DeltaRule.choose(m, B4, VC4, true, NONE)).equals("full")).isTrue();
        Set<String> refused = new TreeSet<>(Collections.singleton(SHA_INC));
        assertWithMessage("refused delta: full").that(type(DeltaRule.choose(m, B4, VC4, false, refused)).equals("full")).isTrue();
        assertWithMessage("a refused delta does not refuse another one")
                .that(type(DeltaRule.choose(m, B5, VC5, false, refused)).equals("delta:c")).isTrue();
        UpdateManifest noFull = manifest(inc(SHA_OLD, B5, 0), inc(SHA_INC, B4, VC4));
        assertWithMessage("no full package, the delta fits: delta")
                .that(type(DeltaRule.choose(noFull, B4, VC4, false, NONE)).equals("delta:b")).isTrue();
        assertWithMessage("no full package, nothing fits: null").that(DeltaRule.choose(noFull, B4, VC5, false, NONE)).isNull();
        // an incremental entry this updater cannot use is skipped, the manifest and its full package stay
        UpdateManifest bad = manifest(full(), inc(SHA_BAD, B4, VC4).replace("\"url\":\"https://", "\"url\":\"http://")
                + "," + pkg("full", SHA_BAD, "") + "," + inc(SHA_BAD, "", 0) + ",{\"type\":\"delta\"}");
        assertWithMessage("malformed incremental entries skipped").that(bad.incremental.isEmpty() && bad.full() != null).isTrue();
        assertWithMessage("malformed incremental: full").that(type(DeltaRule.choose(bad, B4, VC4, false, NONE)).equals("full")).isTrue();
        UpdateManifest old = manifest(full(), null);
        assertWithMessage("manifest without incremental").that(old.incremental.isEmpty() && old.deltas().isEmpty()
                && type(DeltaRule.choose(old, B4, VC4, false, NONE)).equals("full")).isTrue();
        assertWithMessage("deltas: incremental first").that(m.deltas().size() == 2 && m.deltas().get(0).sha256.equals(SHA_INC)).isTrue();
    }

    @Test
    void codes() {
        int[] keep = {0, 52, 48, 60, 51, -1, -2};
        for (int c : keep) assertWithMessage("no fall back on code " + c).that(DeltaRule.applyFailed(c)).isFalse();
        int[] fall = {1, 7, 9, 15, 20, 26, 41};
        for (int c : fall) assertWithMessage("fall back on code " + c).that(DeltaRule.applyFailed(c)).isTrue();
    }

    /**
     * The end of an install (ApplyEnd): code 20 says a partition the install copies changed under it (a tester's X50,
     * 2026-12-01: the vendor wrote xgimiconfig after an HDMI switch), so the same package goes once more before a
     * delta gives way to the full package or a full package shows its error.
     */
    @Test
    void applyEnd() {
        assertWithMessage("success: ready")
                .that(ApplyEnd.of(0, true, 0, false) == ApplyEnd.Next.READY && ApplyEnd.of(0, false, 5, false) == ApplyEnd.Next.READY).isTrue();
        assertWithMessage("updated but not active: ready").that(ApplyEnd.of(52, true, 0, false)).isEqualTo(ApplyEnd.Next.READY);
        // an image with a last copy (Finish): the install ran without the slot switch, 52 asks for the last step
        assertWithMessage("last copy: 52 = the finishing step").that(ApplyEnd.of(52, true, 0, true) == ApplyEnd.Next.FINISH
                && ApplyEnd.of(52, false, 1, true) == ApplyEnd.Next.FINISH).isTrue();
        assertWithMessage("no last copy: 52 = ready as before").that(ApplyEnd.of(52, true, 0, false)).isEqualTo(ApplyEnd.Next.READY);
        assertWithMessage("last copy: the switch's own end 0 = ready").that(ApplyEnd.of(0, true, 0, true)).isEqualTo(ApplyEnd.Next.READY);
        assertWithMessage("last copy: code 20 still the same package again, then the full one")
                .that(ApplyEnd.of(20, true, 0, true) == ApplyEnd.Next.RETRY && ApplyEnd.of(20, true, 1, true) == ApplyEnd.Next.FULL).isTrue();
        assertWithMessage("last copy: other ends as without it").that(ApplyEnd.of(48, true, 0, true) == ApplyEnd.Next.KEEP
                && ApplyEnd.of(15, false, 0, true) == ApplyEnd.Next.ERROR && ApplyEnd.of(-1, true, 0, true) == ApplyEnd.Next.ERROR).isTrue();
        assertWithMessage("the slot switch header: none with a last copy, at once without")
                .that("SWITCH_SLOT_ON_REBOOT=0".equals(ApplyEnd.switchHeader(true)) && "SWITCH_SLOT_ON_REBOOT=1".equals(ApplyEnd.switchHeader(false))).isTrue();
        assertWithMessage("user cancel: the download stays").that(ApplyEnd.of(48, true, 0, false) == ApplyEnd.Next.KEEP
                && ApplyEnd.of(48, false, 1, false) == ApplyEnd.Next.KEEP).isTrue();
        assertWithMessage("delta, code 20 the first time: the same delta again").that(ApplyEnd.of(20, true, 0, false)).isEqualTo(ApplyEnd.Next.RETRY);
        assertWithMessage("full, code 20 the first time: the same package again").that(ApplyEnd.of(20, false, 0, false)).isEqualTo(ApplyEnd.Next.RETRY);
        assertWithMessage("delta, code 20 again: the full package").that(ApplyEnd.of(20, true, 1, false)).isEqualTo(ApplyEnd.Next.FULL);
        assertWithMessage("full, code 20 again: the error").that(ApplyEnd.of(20, false, 1, false) == ApplyEnd.Next.ERROR
                && ApplyEnd.of(20, false, 3, false) == ApplyEnd.Next.ERROR).isTrue();
        assertWithMessage("delta, another update_engine error: the full package at once").that(ApplyEnd.of(15, true, 0, false) == ApplyEnd.Next.FULL
                && ApplyEnd.of(1, true, 0, false) == ApplyEnd.Next.FULL).isTrue();
        assertWithMessage("full, another error: the error").that(ApplyEnd.of(15, false, 0, false)).isEqualTo(ApplyEnd.Next.ERROR);
        assertWithMessage("space and downgrade: the error for both").that(ApplyEnd.of(60, true, 0, false) == ApplyEnd.Next.ERROR
                && ApplyEnd.of(51, true, 0, false) == ApplyEnd.Next.ERROR).isTrue();
        assertWithMessage("no answer from update_engine: the error").that(ApplyEnd.of(-1, true, 0, false) == ApplyEnd.Next.ERROR
                && ApplyEnd.of(-2, false, 0, false) == ApplyEnd.Next.ERROR).isTrue();
        // the count of code 20 ends, per running build and package ("build|sha|n")
        assertWithMessage("nothing stored: 0").that(ApplyEnd.failures("", B4, SHA_INC)).isEqualTo(0);
        String one = ApplyEnd.failed("", B4, SHA_INC);
        assertWithMessage("one end recorded").that(ApplyEnd.failures(one, B4, SHA_INC)).isEqualTo(1);
        assertWithMessage("two ends recorded").that(ApplyEnd.failures(ApplyEnd.failed(one, B4, SHA_INC), B4, SHA_INC)).isEqualTo(2);
        assertWithMessage("another package starts at 0").that(ApplyEnd.failures(one, B4, SHA_FULL) == 0
                && ApplyEnd.failures(ApplyEnd.failed(one, B4, SHA_FULL), B4, SHA_FULL) == 1).isTrue();
        assertWithMessage("another build starts at 0").that(ApplyEnd.failures(one, B5, SHA_INC) == 0
                && ApplyEnd.failures(ApplyEnd.failed(one, B5, SHA_INC), B5, SHA_INC) == 1).isTrue();
        assertWithMessage("garbage stored: 0").that(ApplyEnd.failures("x|y|z", B4, SHA_INC) == 0
                && ApplyEnd.failures(B4 + "|" + SHA_INC + "|", B4, SHA_INC) == 0
                && ApplyEnd.failures(ApplyEnd.failed("x|y|z", B4, SHA_INC), B4, SHA_INC) == 1).isTrue();
        assertWithMessage("no build id: never counted as the same build")
                .that(ApplyEnd.failures(ApplyEnd.failed("", "", SHA_INC), "", SHA_INC)).isEqualTo(0);
    }

    /** The offer of the whole system says why it is not the small package: that one failed on this build. */
    @Test
    void refusedNote() throws Exception {
        UpdateManifest m = manifest(full(), inc(SHA_INC, B4, VC4));
        Set<String> refused = new TreeSet<>(Collections.singleton(SHA_INC));
        assertWithMessage("refused delta of this build: the note").that(DeltaRule.refusedFits(m, B4, VC4, refused)).isTrue();
        assertWithMessage("nothing refused: no note").that(DeltaRule.refusedFits(m, B4, VC4, NONE)).isFalse();
        assertWithMessage("another build: no note").that(DeltaRule.refusedFits(m, B5, VC5, refused)).isFalse();
        assertWithMessage("other version code: no note").that(DeltaRule.refusedFits(m, B4, VC5, refused)).isFalse();
        assertWithMessage("no delta in the manifest: no note").that(!DeltaRule.refusedFits(manifest(full(), null), B4, VC4, refused)).isTrue();
    }
}
