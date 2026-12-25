// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** ElderColorRule over a recording port: the order of the stock dialog, what it reads, and the picture modes that refuse it. */
final class ElderColorRuleTest {
    /** A vendor that keeps the switch and the strength and records every call. */
    private static final class Port implements ElderColorRule.Port {
        int tone, level;
        final List<String> calls = new ArrayList<>();
        @Override public int elderTone() { calls.add("179"); return tone; }
        @Override public boolean elderToneSet(boolean on) { calls.add("180(" + (on ? 1 : 0) + ")"); tone = on ? 1 : 0; return true; }
        @Override public int elderLevel() { calls.add("181"); return level; }
        @Override public boolean elderLevelSet(int l) { calls.add("182(" + l + ")"); level = l; return true; }
    }

    private final Port p = new Port();

    @Test void theStrengthsOfTheStockDialog() throws Exception {
        assertWithMessage("tokens off low medium high").that(ElderColorRule.TOKENS).isEqualTo(new String[]{"off", "low", "medium", "high"});
        assertWithMessage("strengths 0..2").that(ElderColorRule.MAX_LEVEL).isEqualTo(2);
    }

    @Test void aChangeSendsWhatTheDialogSends() throws Exception {
        assertWithMessage("off: the switch alone is read " + p.calls).that("off".equals(ElderColorRule.read(p)) && p.calls.equals(List.of("179"))).isTrue();
        p.calls.clear();
        assertWithMessage("medium set and read back").that(ElderColorRule.set(p, "medium")).isEqualTo("medium");
        assertWithMessage("off -> medium: switch on, then strength 1, then the read " + p.calls)
                .that(p.calls).isEqualTo(List.of("179", "180(1)", "182(1)", "179", "181"));
        p.calls.clear();
        assertWithMessage("on -> high: the switch is not sent again " + p.calls)
                .that("high".equals(ElderColorRule.set(p, "high")) && p.calls.equals(List.of("179", "182(2)", "179", "181"))).isTrue();
        p.calls.clear();
        assertWithMessage("on -> off: only the switch, no strength " + p.calls)
                .that("off".equals(ElderColorRule.set(p, "off")) && p.calls.equals(List.of("179", "180(0)", "179"))).isTrue();
        p.calls.clear();
        assertWithMessage("off -> off: nothing sent " + p.calls).that("off".equals(ElderColorRule.set(p, "off")) && p.calls.equals(List.of("179", "179"))).isTrue();
    }

    @Test void aStrengthOutOfRangeIsNoValueAndAnUnknownWordIsRefused() throws Exception {
        p.tone = 1;
        p.level = 7;
        assertWithMessage("a strength out of range reads as no value").that(ElderColorRule.read(p)).isNull();
        p.calls.clear();
        assertThrows(IllegalArgumentException.class, () -> ElderColorRule.set(p, "max"));
        assertWithMessage("an unknown word sends nothing").that(p.calls).isEmpty();
    }

    @Test void thePictureModesThatRefuseIt() throws Exception {
        for (int m : new int[]{6, 25, 5, 29}) assertWithMessage("mode " + m + " refuses senior colour (office, performance, colour accuracy)").that(ElderColorRule.allowed(m)).isFalse();
        for (int m : new int[]{1, 9, 10, 26, 0}) assertWithMessage("mode " + m + " takes senior colour").that(ElderColorRule.allowed(m)).isTrue();
        assertWithMessage("office modes 6 and 25").that(ElderColorRule.officeMode(6) && ElderColorRule.officeMode(25) && !ElderColorRule.officeMode(5)).isTrue();
        assertWithMessage("the lock note").that(ElderColorRule.NOTE).isEqualTo("lumen_m_elder_mode_lock");
    }

    @Test void theTemperatureIsAnUnsignedByte() throws Exception {
        assertWithMessage("temperature text: unsigned byte, none without a read")
                .that("41 \u00B0C".equals(TemperatureText.of(41)) && "200 \u00B0C".equals(TemperatureText.of((byte) 200))
                        && TemperatureText.of((Integer) null) == null).isTrue();
    }
}
