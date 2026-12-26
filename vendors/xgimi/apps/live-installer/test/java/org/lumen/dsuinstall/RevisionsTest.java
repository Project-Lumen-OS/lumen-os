// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Which stock version of a projector is open for the install. Everything that nobody has decided about is refused. */
final class RevisionsTest {
    @AfterEach
    void theShippedTable() { Revisions.rows = Revisions.TABLE; }

    private static Revisions.Row row(String profile, String model, String version, RevisionVerdict verdict) {
        return new Revisions.Row(profile, model, "Neutral " + model, version, verdict, "Product_" + model, null, null);
    }

    /** two codes of one image and a sister with the same stock version */
    private static void neutral() {
        Revisions.rows = Arrays.asList(row("one", "N0001", "1.2.3", RevisionVerdict.LIVE), row("one", "N0001", "1.2.4", RevisionVerdict.DRY),
                row("one", "N0002", "1.2.4", RevisionVerdict.LIVE), row("two", "N0003", "1.2.4", RevisionVerdict.DRY));
    }

    @Test
    void aRowCountsForItsCodeAndItsExactVersion() {
        neutral();
        assertThat(Revisions.lookup("one", "N0001", "v1.2.3").verdict).isEqualTo(RevisionVerdict.LIVE);
        assertThat(Revisions.lookup("one", "N0001", "1.2.4").verdict).isEqualTo(RevisionVerdict.DRY);
        assertThat(Revisions.lookup("one", "N0002", "1.2.4").verdict).isEqualTo(RevisionVerdict.LIVE);
        assertThat(Revisions.models("one")).containsExactly("N0001", "N0002").inOrder();
        assertThat(Revisions.live("one")).containsExactly("N0001 1.2.3", "N0002 1.2.4").inOrder();
        assertThat(Revisions.liveVersions("N0001")).containsExactly("1.2.3");
        assertThat(Revisions.liveVersions("N0003")).isEmpty();
    }

    @Test
    void whatIsOpenForASisterIsRefusedWithoutARowOfItsOwn() {
        neutral();
        Revisions.Row r = Revisions.lookup("one", "N0002", "1.2.3");
        assertThat(r.verdict).isEqualTo(RevisionVerdict.REFUSE);
        assertThat(r.label).isEqualTo("Neutral N0002");
        assertThat(r.note).isEqualTo("this stock firmware of the Neutral N0002 is not supported (install on: 1.2.4)");
        assertThat(Revisions.lookup("two", "N0003", "9.9.9").note).endsWith("(install on: no version yet; trial and dry run on: 1.2.4)");
        assertThat(Revisions.lookup("one", "N0003", "1.2.4")).isNull();
        assertThat(Revisions.lookup("one", "N0009", "1.2.4")).isNull();
    }

    @Test
    void anUnknownVersionOfEveryShippedModelIsRefused() {
        for (Revisions.Row known : Revisions.TABLE)
            for (String version : new String[] {null, "", "eng.build", "v", "*", "9.9.9", known.version + ".1", known.version + "00", "0" + known.version, known.version.substring(0, known.version.lastIndexOf('.'))})
                assertWithMessage(known + " asked with " + version).that(Revisions.lookup(known.profile, known.model, version).verdict).isEqualTo(RevisionVerdict.REFUSE);
    }

    @Test
    void theShippedTableCanBeUsed() {
        for (Revisions.Row r : Revisions.TABLE) {
            assertWithMessage("the profile of " + r).that(Profile.of(r.model).id).isEqualTo(r.profile);
            assertWithMessage("found again: " + r).that(Revisions.lookup(r.profile, r.model, r.version)).isSameInstanceAs(r);
            // the installer compares the product with the projector, and tells the reason of a refusal
            if (r.verdict != RevisionVerdict.REFUSE) assertWithMessage("the product of " + r).that(r.product).startsWith("Product_");
            if (r.verdict != RevisionVerdict.LIVE) assertWithMessage("the reason of " + r).that(r.note).isNotEmpty();
        }
        for (Profile p : Profile.ALL) assertWithMessage("rows of " + p.model).that(Revisions.models(p.id)).contains(p.model);
    }

    @Test
    void theStockVersionIsThatOfTheVendor() {
        for (Map.Entry<String, String> e : Map.of("v6.16.24", "6.16.24", " V6.17.12 ", "6.17.12", "6.17.12", "6.17.12", "eng.build", "", "6", "").entrySet())
            assertWithMessage(e.getKey()).that(Revisions.normalize(e.getKey())).isEqualTo(e.getValue());
        assertThat(Revisions.normalize(null)).isEmpty();
        String fingerprint = "XGIMI/Product_x/x:13/TP1A.220624.021.A1/v6.17.12:user/dev-keys";
        assertThat(Revisions.stockVersion(Props.of("ro.vendor.build.version.incremental", "v6.16.24", "ro.vendor.build.fingerprint", fingerprint))).isEqualTo("6.16.24");
        assertThat(Revisions.stockVersion(Props.of("ro.vendor.build.fingerprint", fingerprint))).isEqualTo("6.17.12");
        assertThat(Revisions.stockVersion(Props.of("ro.vendor.build.fingerprint", "XGIMI/x/x:13/TP1A/1234:user/dev-keys"))).isEmpty();
        assertThat(Revisions.stockVersion(Props.of())).isEmpty();
    }

    @Test
    void aProjectorWithoutADecisionHasNoProfile() {
        List<String> none = Arrays.asList("G0058", "G0104", "G0109", "G0110", "G0147", "G0153", "KD11CN", "G0101", "G9999", "g0111", "");
        for (String model : none) assertWithMessage(model).that(Profile.of(model)).isNull();
        assertThat(Profile.of(null)).isNull();
    }

    /** a stock that is open for trials says so in the report, and an open one needs no reason */
    @Test
    void theReasonOfARow() {
        for (Revisions.Row r : Revisions.TABLE) {
            if (r.verdict == RevisionVerdict.LIVE) assertWithMessage(r.toString()).that(r.note).isNull();
            else assertWithMessage(r.toString()).that(r.note).isNotEmpty();
            assertThat(r.toString()).isEqualTo(r.profile + " " + r.model + " " + r.version + " " + r.verdict);
        }
        assertThat(new Revisions.Row("p", "m", "l", "1", RevisionVerdict.DRY, null, null, null).note).isEqualTo("trial and dry run only on this stock version");
        assertThat(new Revisions.Row("p", "m", "l", "1", RevisionVerdict.DRY, null, null, "why").note).isEqualTo("why");
        assertThat(new Revisions.Row("p", "m", "l", "1", RevisionVerdict.REFUSE, null, null, null).note).isNull();
    }
}
