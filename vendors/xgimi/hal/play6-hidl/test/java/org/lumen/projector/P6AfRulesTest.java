// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/**
 * What the Play 6 vendor says about its autofocus: the report 330 begins and ends the busy time (its hall autofocus never
 * sends 4 / 8 / 333-335), and 18 with the stock value is the one notice that fine tuning by hand is due. The reports are as a
 * Play 6 sends them.
 */
public final class P6AfRulesTest {
    private static final String START = report("AutoFocusing", "start"), END = report("AutoFocusing", "end");

    private static String report(String what, String action) {
        return "{\"ev_describe\":\"" + what + "\",\"classify_code\":5,\"sub_classify_code\":42,\"version_code\":2,\"attribute\":["
                + "{\"key\":\"action\",\"value\":\"" + action + "\"},{\"key\":\"trigger_type\",\"value\":\"remote_control\"},"
                + "{\"key\":\"focus_type\",\"value\":\"hall\"},{\"key\":\"tof_distance\",\"value\":null},{\"key\":\"cur_pos\",\"value\":212}]}";
    }

    @Test
    public void anAutofocusReportBeginsAndEnds() {
        assertThat(P6AfRules.report330(START)).isEqualTo(P6AfRules.REPORT_AF_START);
        assertThat(P6AfRules.report330(START.replace("remote_control", "after_ak"))).isEqualTo(P6AfRules.REPORT_AF_START);
        assertThat(P6AfRules.report330(END)).isEqualTo(P6AfRules.REPORT_AF_END);
        assertThat(P6AfRules.report330("{ \"ev_describe\" : \"AutoFocusing\", \"attribute\" : [ { \"key\" : \"action\" , \"value\" : \"end\" } ] }"))
                .isEqualTo(P6AfRules.REPORT_AF_END);
    }

    @Test
    public void otherReportsAndBrokenOnesAreNone() {
        for (String s : new String[] {null, "", "{\"ev_describe\":\"Auto", report("AutoKeystone", "start"),
                "{\"ev_describe\":\"ChildEyeProtectionFromHardware\",\"attribute\":[]}", "{\"ev_describe\":\"AutoFocusing\",\"attribute\":[]}",
                "{\"ev_describe\":\"AutoFocusing\",\"attribute\":[{\"key\":\"trigger_type\",\"value\":\"start\"}]}"}) {
            assertThat(P6AfRules.report330(s)).isEqualTo(P6AfRules.REPORT_NONE);
        }
    }

    @Test
    public void fineTuningIsOfferedOnTheStockWordOnly() {
        assertThat(P6AfRules.fineTuneHint(18, "AF_Success_Into_Adjust")).isTrue();
        for (String s : new String[] {null, "", "AF_Fail", "af_success_into_adjust"}) assertThat(P6AfRules.fineTuneHint(18, s)).isFalse();
        for (int type : new int[] {0, 2, 5, 12, 302, 330}) assertThat(P6AfRules.fineTuneHint(type, "AF_Success_Into_Adjust")).isFalse();
    }

    @Test
    public void onlyTheEndEventsClearTheBusyTime() {
        for (int type : new int[] {5, 2, 18}) assertThat(P6AfRules.clearsBusy(type)).isTrue();
        for (int type : new int[] {0, 1, 4, 8, 12, 302, 330, 333}) assertThat(P6AfRules.clearsBusy(type)).isFalse();
    }
}
