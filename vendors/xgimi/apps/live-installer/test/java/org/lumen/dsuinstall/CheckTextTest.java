// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.icons.IconStatus;

/**
 * What a person reads instead of the lines of the engine. That every line which an install can say has a text is asked after each test with
 * a made-up projector ({@link FreshFolder}).
 */
final class CheckTextTest {
    private static List<String> screen(String... report) {
        List<String> out = new ArrayList<>();
        for (String[] f : CheckText.screen(report)) out.add(f[0] + " " + f[1]);
        return out;
    }

    /** the product and the folder of the model are one thing for a person */
    @Test
    void oneLineForOneThing() {
        assertThat(screen("0\tmodel\tG0111", "0\tproduct\tx", "0\tconfig\tx", "0\teye\ton")).containsExactly("0 det_model", "0 det_firmware", "0 det_eye").inOrder();
        assertThat(screen("0\tproduct\tok", "1\tconfig\tnot readable")).containsExactly("1 det_firmware_warn");
        assertThat(screen("1\tproduct\tempty", "0\tconfig\tok")).containsExactly("1 det_firmware_warn");
        assertThat(screen("2\tproduct\tx", "2\tconfig\ty")).containsExactly("2 chk_product", "2 chk_config").inOrder();
        assertThat(screen("junk", "")).isEmpty();
    }

    @Test
    void aLineHasALevelAndThreeFields() {
        assertThat(CheckText.parse("3\tpower\tx\ty")).asList().containsExactly("3", "power", "x\ty").inOrder();
        for (String no : new String[] {"4\tdsu\tx", "0\tdsu", "WOULD: write", ""}) assertWithMessage(no).that(CheckText.parse(no)).isNull();
    }

    private static void texts(String... levelIdTextKey) {
        for (int i = 0; i < levelIdTextKey.length; i += 4)
            assertWithMessage(levelIdTextKey[i] + " " + levelIdTextKey[i + 1] + " " + levelIdTextKey[i + 2])
                    .that(CheckText.key(levelIdTextKey[i], levelIdTextKey[i + 1], levelIdTextKey[i + 2])).isEqualTo(levelIdTextKey[i + 3]);
    }

    @Test
    void theTextOfALine() {
        texts("0", "revision", "x", "det_revision", "3", "revision", "x", "det_revision_info",
                "1", "ota", "no update pending, an XGIMI update for slot b was being prepared (x): installing replaces it", "det_ota_replaced",
                "1", "ota", "no update pending (unknown)", "det_ota_warn", "0", "ota", "no update pending (none)", "det_ota",
                "0", "google", "Google services: yes, 23 files of MindTheGapps.zip checked", "det_google_yes",
                "3", "google", "Google services: yes (the add-on is built at check time)", "det_google_yes",
                "0", "google", "Google services: inside this image", "det_google_inside", "0", "google", "Google services: no (can be chosen)", "det_google_no");
    }

    @Test
    void theReasonOfARefusal() {
        texts("2", "eye", "eye protection is off", "chk_eye", "2", "report", "x", "chk_internal",
                "2", "super", "no plan for slot b: no free region of 1090805760 bytes in super for system (12 MiB free)", "chk_super_room",
                "2", "super", "no plan for slot b: group group_oem_b would hold 5000 bytes > maximum 4000", "chk_super_room",
                "2", "super", "no plan for slot b: source partition odm_a is not in this projector's profile", "chk_super",
                "2", "google", "Google services: not downloaded", "chk_google_missing", "2", "google", "sha256 differs", "chk_google_bad",
                "2", "google", "this image cannot add them", "google_fixed_off", "2", "google", "they cannot be left out", "google_fixed_on",
                "2", "google", "no update channel for Google services", "chk_google_channel", "2", "google", "x", "chk_google");
    }

    /** the numbers of a refusal for want of space, a byte more is a megabyte more */
    @Test
    void whatIsMissing() throws Exception {
        String said = "no plan for slot b: no free region of 5 bytes in super for system (12 MiB free, x)" + CheckText.needs((1000L << 20) + 1, (12L << 20) + 9) + CheckText.WITHOUT_GOOGLE;
        assertThat(CheckText.room(said)).asList().containsExactly("1001", "12").inOrder();
        assertThat(CheckText.room(CheckText.needs(1, -1))).asList().containsExactly("1", "0").inOrder();
        assertThat(CheckText.room("no free region of 5 bytes in super for system (12 MiB free, largest piece 1 MiB of 64 MiB)")).isNull();
        texts("2", "super", said, "chk_super_room", "2", "data", "too little space" + CheckText.needs(1, 0), "chk_data");
        assertThat(FreshFolder.texts()).containsAtLeast("chk_need", "chk_data", "chk_super_google");
    }

    /** a line that this app does not know yet is still a sentence, never the words of the engine */
    @Test
    void aLineThatNobodyKnows() throws Exception {
        texts("0", "new_check", "x", CheckText.OTHER, "3", "new_check", "x", CheckText.OTHER, "1", "new_check", "x", CheckText.OTHER_WARN);
        assertThat(FreshFolder.texts()).containsAtLeast(CheckText.OTHER, CheckText.OTHER_WARN, CheckText.FAIL_OTHER);
    }

    @Test
    void theMarkOfALevel() {
        assertThat(Arrays.asList(CheckText.mark("0"), CheckText.mark("1"), CheckText.mark("2"), CheckText.mark("3")))
                .containsExactly(IconStatus.DONE, IconStatus.WARN, IconStatus.FAILED, IconStatus.INFO).inOrder();
    }

    /** refused, "update first" where another version installs, a trial only where none does */
    @Test
    void whyAProjectorDoesNotInstallYet() throws Exception {
        List<String> none = Collections.emptyList(), one = Collections.singletonList("1.2.64");
        for (Object[] c : new Object[][] {{"refuse", one, "gate_refuse"}, {"refuse", none, "gate_refuse"}, {"dry", one, "gate_dry"}, {"dry", none, "gate_trial"},
                {"", one, "plan_only"}, {"live", none, "plan_only"}}) {
            @SuppressWarnings("unchecked") String key = CheckText.gateKey((String) c[0], (List<String>) c[1]);
            assertWithMessage(c[0] + " " + c[1]).that(key).isEqualTo(c[2]);
            assertThat(FreshFolder.texts()).contains(key);
        }
    }

    /** the number that a person reads out for help: the step, then the rule. A number never changes its meaning */
    @Test
    void theHelpNumber() {
        List<String> steps = Arrays.asList(Engine.STEPS);
        for (String[] c : new String[][] {{"check", "check", "01-01"}, {"verify", "verify", "02-02"}, {"verify", "leftover", "02-03"}, {"unbootable", "unbootable", "03-04"},
                {"backup", "backup", "04-05"}, {"slots", "slots", "05-06"}, {"table", "table", "10-07"}, {"activate", "activate", "12-08"}, {"vbmeta", "guard", "06-09"},
                {"vbmeta", "write", "06-10"}, {"system", "plan", "07-11"}, {"system", "system", "07-12"}, {"google", "google", "09-13"}, {"system", "io", "07-14"},
                {"system", "stale", "07-15"}, {"system", "lumen_dsu_system", "07-16"}, {"blobs", "lumen_dsu_blobs", "08-17"}, {"google", "lumen_dsu_gapps", "09-18"}})
            assertWithMessage(c[0] + " " + c[1]).that(CheckText.helpCode(steps, c[0], c[1])).isEqualTo(c[2]);
        assertThat(CheckText.helpCode(steps, "x", "y")).isEqualTo("00-00");
        assertThat(CheckText.FAILS).containsNoDuplicates();
    }
}
