// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** Which events of a vendor turn a projector off. One too many takes the projector from somebody in the middle of a film, one too few leaves a hot one on. */
final class HeatWordsTest {
    private static final String HEAD = "type\ttext\tfault\tseconds\tsource\n", ROW = "4\tHot\tHOT\t15\tWarnTip\n";

    private static HeatWords xgimi() throws Exception {
        return HeatWords.parse(Files.readString(Path.of(System.getProperty("lumen.root"), "vendors/xgimi/heat_events.tsv")));
    }

    /** The numbers are those of WarnTipUIV2 in its SystemUI. */
    @Test void theWordsOfTheStockHaveItsSeconds() throws Exception {
        HeatWords w = xgimi();
        for (int type : new int[] {-1, 0, 4, 9}) {
            assertThat(w.of(type, "HightPowernDown")).isEqualTo(new HeatWords.End(HeatFault.HOT, 15));
            assertThat(w.of(type, "TempException")).isEqualTo(new HeatWords.End(HeatFault.UNREAD, 30));
            assertThat(w.of(type, "fan_status_err")).isEqualTo(new HeatWords.End(HeatFault.FAN, 15));
        }
        assertThat(w.of(0, "1")).isEqualTo(new HeatWords.End(HeatFault.FAN, 15));
    }

    @Test void nothingElseEndsAProjector() throws Exception {
        HeatWords w = xgimi();
        for (int type = -1; type < 10; type++) {
            for (String text : new String[] {null, "", "0", "2", "10", " 1", "HighPowerDown", "hightpowerndown", "HightPowernDown ", "HightPowernDown 60", "Temp", "TempExceptions", "envTempAbnormal",
                    "HightAlarm", "mcu_status_err", "fan_status_ok", "{\"fan\":1}", "HL_HIGHTEMP"}) {
                assertWithMessage(type + " " + text).that(w.of(type, text)).isNull();
            }
            // the temperature and the very hot projector bring the same text with another number
            if (type != 0) assertWithMessage(type + " 1").that(w.of(type, "1")).isNull();
        }
    }

    /** One that is read halfway would leave a fault without its end, and nobody would know. */
    @Test void aTableWithAFaultIsNone() {
        assertThat(HeatWords.parse("# a note\n\n" + HEAD + ROW).of(4, "Hot")).isEqualTo(new HeatWords.End(HeatFault.HOT, 15));
        String[] broken = {"", HEAD, ROW, "# type\ttext\tfault\tseconds\tsource\n" + ROW, HEAD + "4\tHot\tHOT\t15\n", HEAD + "4\tHot\tHOT\t15\tWarnTip\tmore\n", HEAD + "4\t\tHOT\t15\tWarnTip\n",
                HEAD + "4\tHot\tHOT\t15\t\n", HEAD + "4\tHot\tWARM\t15\tWarnTip\n", HEAD + "4\tHot\tHOT\t0\tWarnTip\n", HEAD + "4\tHot\tHOT\t61\tWarnTip\n", HEAD + "4\tHot\tHOT\tsoon\tWarnTip\n",
                HEAD + "any\tHot\tHOT\t15\tWarnTip\n", HEAD + ROW + ROW};
        for (String t : broken) assertThrows(IllegalArgumentException.class, () -> HeatWords.parse(t), t);
        assertThat(HeatWords.parse(HEAD + "4\tHot\tHOT\t1\tWarnTip\n").of(4, "Hot").seconds()).isEqualTo(1);
        assertThat(HeatWords.parse(HEAD + "4\tHot\tHOT\t60\tWarnTip\n").of(4, "Hot").seconds()).isEqualTo(60);
    }
}
