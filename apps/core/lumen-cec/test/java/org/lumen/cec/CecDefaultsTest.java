// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.cec;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.cec.CecSetting.TV_SEND_STANDBY_ON_SLEEP;
import static org.lumen.cec.CecSetting.TV_WAKE_ON_ONE_TOUCH_PLAY;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The HDMI-CEC defaults of every image (vendors/xgimi/cec_defaults.tsv) and the steps that a unit runs once after an update. */
final class CecDefaultsTest {
    private static final CecSetting WAKE = TV_WAKE_ON_ONE_TOUCH_PLAY, STANDBY = TV_SEND_STANDBY_ON_SLEEP;
    private static final String HB = "goat_elegant", Z9X = "horse_popular", PLAY6 = "dragon_healthy";
    private static final String[] OTHERS = {Z9X, "g0111", "g0100", "g0155", "g0170", "h0061", "h0062", "h0063"};

    private final List<String> log = new ArrayList<>();

    private static CecDefaults shipped() throws IOException {
        return CecDefaults.parse(Files.readString(Path.of(System.getProperty("lumen.root"), "vendors/xgimi/cec_defaults.tsv")));
    }

    /** A table with every default and nothing else. */
    private static String base() {
        StringBuilder b = new StringBuilder();
        for (CecSetting s : CecSetting.values()) b.append("default ").append(s.key).append(s.writable() ? " 0\n" : " x\n");
        return b.toString();
    }

    private static final String OWNER = "owner tv_send_standby_on_sleep 1\nowner tv_wake_on_one_touch_play 1\n";

    private static void refused(String lines) {
        assertThrows(IllegalArgumentException.class, () -> CecDefaults.parse(base() + lines), lines);
    }

    // ------------------------------------------------------------------ the table

    @Test void theStockOfEveryModel() throws IOException {
        CecDefaults t = shipped();
        for (String d : new String[] {HB, Z9X, "g0111", "g0100", "g0155", "g0170", "h0061", "h0062", "h0063"}) {
            assertWithMessage(d).that(t.stock(d, STANDBY)).isEqualTo("0");
            assertWithMessage(d).that(t.stock(d, WAKE)).isEqualTo("0");
            assertWithMessage(d).that(t.stock(d, CecSetting.HDMI_CEC_ENABLED)).isEqualTo("1");
            assertWithMessage(d).that(t.stock(d, CecSetting.SET_MENU_LANGUAGE)).isEqualTo("1");
            assertWithMessage(d).that(t.stock(d, CecSetting.POWER_CONTROL_MODE)).isEqualTo("to_tv_and_audio_system");
        }
        assertWithMessage("Android 11").that(t.stock(PLAY6, WAKE)).isEqualTo("1");
        assertThat(t.stock(PLAY6, STANDBY)).isEqualTo("0");
    }

    @Test void theImagesTurnOnWithADeviceAndLeaveTheDevicesOn() throws IOException {
        CecDefaults t = shipped();
        for (String d : new String[] {HB, Z9X, PLAY6, "g0111"}) {
            assertWithMessage(d).that(t.value(d, WAKE)).isEqualTo("1");
            assertWithMessage(d).that(t.value(d, STANDBY)).isEqualTo("0");
        }
        assertThat(t.allOn()).doesNotContain(CecRow.SEND_STANDBY);
    }

    @Test void onlyTheHbGoesBackToStockOnce() throws IOException {
        CecDefaults t = shipped();
        assertThat(t.resets(HB)).containsExactly(WAKE);
        for (String d : OTHERS) assertWithMessage(d).that(t.resets(d)).isEmpty();
        assertThat(t.resets(PLAY6)).isEmpty();
    }

    /**
     * RequestSadAction asks the soundbar for four codecs per message, and every answer makes the vendor of the HB write the EDID of the
     * inputs again. The stock asks once, for AC-3, DTS, E-AC-3 and TrueHD.
     */
    @Test void aSoundbarIsAskedForItsCodecsOnce() throws IOException {
        List<String> asked = new ArrayList<>();
        CecDefaults t = shipped();
        for (CecSetting s : CecSetting.values()) if (s.key.startsWith("query_sad_") && "1".equals(t.value(HB, s))) asked.add(s.key.substring(10));
        assertThat(asked).containsExactly("dd", "dts", "ddp", "truehd");
    }

    @Test void aTableWithAMistakeIsRefused() {
        CecDefaults.parse("# x\n\n" + base() + "  # y\n");
        assertThrows(IllegalArgumentException.class, () -> CecDefaults.parse(base().replace("default set_menu_language x\n", "")));
        refused("default tv_wake_on_one_touch_play 1\n");                    // twice
        refused("default tv_auto_power 1\n");                                // unknown
        refused("value tv_wake_on_one_touch_play 1\n");
        refused("device x tv_wake_on_one_touch_play on\n");                  // 0 or 1
        refused("reset x power_control_mode\n");                             // the app never writes it
        refused("reset x tv_wake_on_one_touch_play\nreset x tv_wake_on_one_touch_play\n");
        refused("reset x tv_wake_on_one_touch_play now\n");
        refused("stock_again tv_send_standby_on_sleep 1\n");                 // no value of ours to take back
        refused(OWNER + "stock_again tv_send_standby_on_sleep 2\n");
        refused(OWNER + "owner power_control_mode none\nstock_again power_control_mode 1\n");
    }

    @Test void aLineOfADeviceWinsOverTheDefaultThere() {
        CecDefaults t = CecDefaults.parse(base() + "device p6 tv_wake_on_one_touch_play 1\n");
        assertThat(t.stock("p6", WAKE)).isEqualTo("1");
        assertThat(t.stock("hb", WAKE)).isEqualTo("0");
    }

    @Test void ourValueStandsUntilItGoesBackToStock() {
        CecDefaults ours = CecDefaults.parse(base() + OWNER + "stock_again tv_send_standby_on_sleep 0\n");
        CecDefaults back = CecDefaults.parse(base() + OWNER + "stock_again tv_send_standby_on_sleep 1\n");
        assertThat(ours.value(HB, STANDBY)).isEqualTo("1");
        assertThat(ours.stock(HB, STANDBY)).isEqualTo("0");
        assertThat(ours.allOn()).isEqualTo(CecDefaults.ALL_ON);
        assertThat(back.value(HB, STANDBY)).isEqualTo("0");
        assertThat(back.value(HB, WAKE)).isEqualTo("1");
        assertThat(back.allOn()).hasSize(CecDefaults.ALL_ON.size() - 1);
    }

    // ------------------------------------------------------------------ the switches of a device back to stock

    /** A unit with one value for each switch. */
    private static final class Unit implements CecDefaults.Unit {
        final Map<CecSetting, Boolean> on = new EnumMap<>(CecSetting.class);
        final Set<CecSetting> held = EnumSet.noneOf(CecSetting.class);
        final Set<CecRow> chose = EnumSet.noneOf(CecRow.class);
        final List<String> writes = new ArrayList<>();
        boolean refuses;

        Unit with(CecSetting s, boolean v) {
            on.put(s, v);
            return this;
        }

        @Override public Boolean on(CecSetting s) { return on.get(s); }

        @Override public boolean set(CecSetting s, boolean v) {
            writes.add(s.key + "=" + v);
            if (!refuses) on.put(s, v);
            return !refuses;
        }

        @Override public boolean heldOff(CecSetting s) { return held.contains(s); }

        @Override public void dropHold(CecSetting s) { held.remove(s); }

        @Override public boolean userChose(CecRow r) { return chose.contains(r); }
    }

    @Test void aValueThatTheOldImageStoredGoesBackToStock() throws IOException {
        Unit u = new Unit().with(WAKE, true);
        assertThat(shipped().apply(HB, u, log)).isTrue();
        assertThat(u.on.get(WAKE)).isFalse();
        assertThat(log.get(0)).contains("1 -> stock 0");
        u.writes.clear();
        assertThat(shipped().apply(HB, u, log)).isTrue();
        assertThat(u.writes).isEmpty();
    }

    @Test void theChoiceOfTheUserStays() throws IOException {
        Unit u = new Unit().with(WAKE, true);
        u.chose.add(CecRow.WAKE);
        assertThat(shipped().apply(HB, u, log)).isTrue();
        assertThat(u.writes).isEmpty();
        Unit other = new Unit().with(WAKE, true);
        other.chose.add(CecRow.SEND_STANDBY);
        shipped().apply(HB, other, log);
        assertWithMessage("a choice on another row").that(other.on.get(WAKE)).isFalse();
    }

    /** A power off holds the switch off: it counts as on, and the start after it gives back what is stock. */
    @Test void aHeldSwitchCountsAsOn() throws IOException {
        Unit u = new Unit().with(WAKE, false);
        u.held.add(WAKE);
        assertThat(shipped().apply(HB, u, log)).isTrue();
        assertThat(u.writes).isEmpty();
        assertThat(u.held).isEmpty();
        Unit on = new Unit().with(WAKE, false).with(STANDBY, false);
        on.held.add(WAKE);
        CecDefaults.parse(base() + "device p6 tv_wake_on_one_touch_play 1\nreset p6 tv_wake_on_one_touch_play\n").apply("p6", on, log);
        assertWithMessage("on is stock there").that(on.held).containsExactly(WAKE);
        assertThat(on.writes).isEmpty();
    }

    @Test void whatCannotBeReadOrWrittenIsTriedAtTheNextStart() throws IOException {
        Unit unknown = new Unit();
        assertThat(shipped().apply(HB, unknown, log)).isFalse();
        assertThat(unknown.writes).isEmpty();
        Unit refuses = new Unit().with(WAKE, true);
        refuses.held.add(WAKE);
        refuses.refuses = true;
        assertThat(shipped().apply(HB, refuses, log)).isFalse();
        assertThat(refuses.held).containsExactly(WAKE);
    }

    @Test void aModelWithoutALineIsLeftAlone() throws IOException {
        Unit u = new Unit().with(WAKE, true).with(STANDBY, true);
        assertThat(shipped().apply(Z9X, u, log)).isTrue();
        assertThat(u.writes).isEmpty();
    }

    @Test void ourValueGoesBackToStockForEverybodyOnce() {
        CecDefaults t = CecDefaults.parse(base() + OWNER + "stock_again tv_send_standby_on_sleep 1\n");
        Unit u = new Unit().with(STANDBY, true);
        u.chose.add(CecRow.SEND_STANDBY);
        assertThat(t.stockAgainOnce(HB, u, log)).isTrue();
        assertThat(u.writes).containsExactly("tv_send_standby_on_sleep=false");
        assertThat(t.stockAgainOnce(HB, u, log)).isTrue();
        assertThat(u.writes).hasSize(1);
        assertThat(t.stockAgainOnce(HB, new Unit(), log)).isFalse();
        Unit kept = new Unit().with(STANDBY, true);
        assertThat(CecDefaults.parse(base() + OWNER + "stock_again tv_send_standby_on_sleep 0\n").stockAgainOnce(HB, kept, log)).isTrue();
        assertThat(kept.writes).isEmpty();
    }

    // ------------------------------------------------------------------ every switch on, once

    private static final class Rows implements CecDefaults.Rows {
        final Map<CecRow, Boolean> on = new EnumMap<>(CecRow.class);
        final Set<CecRow> absent = EnumSet.noneOf(CecRow.class);
        boolean done, refuses;
        int writes;

        Rows() { for (CecRow r : CecDefaults.ALL_ON) on.put(r, false); }

        @Override public Boolean on(CecRow r) { return on.get(r); }

        @Override public boolean absent(CecRow r) { return absent.contains(r); }

        @Override public boolean set(CecRow r, boolean v) {
            if (refuses) return false;
            writes++;
            on.put(r, v);
            return true;
        }

        @Override public boolean done() { return done; }

        @Override public void markDone() { done = true; }
    }

    @Test void everySwitchGoesOnOnceAndThenTheUserDecides() {
        Rows r = new Rows();
        r.on.put(CecRow.MASTER, true);
        assertThat(CecDefaults.allOnOnce(r, CecDefaults.ALL_ON, log)).isTrue();
        assertThat(r.on.values()).doesNotContain(false);
        assertThat(r.writes).isEqualTo(CecDefaults.ALL_ON.size() - 1);
        r.on.put(CecRow.WAKE, false);
        assertThat(CecDefaults.allOnOnce(r, CecDefaults.ALL_ON, log)).isFalse();
        assertThat(r.on.get(CecRow.WAKE)).isFalse();
    }

    @Test void itIsDoneOnlyWhenEveryRowOfTheProjectorIsOn() {
        Rows r = new Rows();
        r.on.put(CecRow.WAKE, null);
        r.absent.add(CecRow.REMOTE);
        CecDefaults.allOnOnce(r, CecDefaults.ALL_ON, log);
        assertThat(r.done).isFalse();
        r.on.put(CecRow.WAKE, false);
        CecDefaults.allOnOnce(r, CecDefaults.ALL_ON, log);
        assertThat(r.done).isTrue();
        assertThat(r.on.get(CecRow.WAKE)).isTrue();
        assertThat(r.on.get(CecRow.REMOTE)).isFalse();
        Rows refuses = new Rows();
        refuses.refuses = true;
        CecDefaults.allOnOnce(refuses, CecDefaults.ALL_ON, log);
        assertThat(refuses.done).isFalse();
    }
}
