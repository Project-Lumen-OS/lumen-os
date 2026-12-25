// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The commands of the serial port as the vendor hands them on, and the address of a projector on a line of several. */
public final class SerialCommandTest {
    private static SerialAction of(String text) { return SerialCommand.parse(text) == null ? null : SerialCommand.parse(text).action; }

    @Test
    void everyCommandOfTheStock() {
        assertThat(of("01:2")).isEqualTo(SerialAction.SOURCE);
        assertThat(of("02:0")).isEqualTo(SerialAction.INPUT_LIST);
        assertThat(of("03:35")).isEqualTo(SerialAction.PICTURE_MODE);
        assertThat(of("04:3")).isEqualTo(SerialAction.SOUND_MODE);
        assertThat(of("10:0")).isEqualTo(SerialAction.RESET_PICTURES);
        assertThat(of("11:3")).isEqualTo(SerialAction.SETTINGS_SYNC);
        assertThat(of("0E:2")).isEqualTo(SerialAction.SUPER_FRAME);
        assertThat(SerialCommand.parse("0E:2").value).isEqualTo(SerialCommand.FRAME_TOP);
        assertThat(SerialCommand.parse("03:35").value).isEqualTo(35);
        assertThat(SerialCommand.parse("06:0").value).isEqualTo(SerialCommand.RESET_CLEAR_DATA);
        assertThat(SerialCommand.parse("06:1").value).isEqualTo(SerialCommand.RESET_KEEP_APPS);
        for (String none : new String[] {null, "", "99:1", "02:1", "05:x", "03:"}) assertWithMessage(none).that(SerialCommand.parse(none)).isNull();
    }

    @Test
    void aNumberMeansWhatTheStockMakesOfIt() {
        assertThat(SerialCommand.parse("01:2").hdmiPort()).isEqualTo(2);
        for (String other : new String[] {"01:0", "01:4", "01:10", "01:20"}) assertWithMessage(other).that(SerialCommand.parse(other).hdmiPort()).isEqualTo(-1);
        assertThat(SerialCommand.parse("05:15").light()).isEqualTo(10);
        assertThat(SerialCommand.parse("05:0").light()).isEqualTo(1);
        assertThat(SerialCommand.parse("05:7").light()).isEqualTo(7);
    }

    @Test
    void anAddressIsALetterAndANumber() {
        assertThat(SerialId.parse("B,4").group).isEqualTo("B");
        assertThat(SerialId.parse(" Z , 20 ").number).isEqualTo(20);
        for (String none : new String[] {null, "", "A", "A,x", "A,21", "A,-1", "a,1", "AB,1", "A,1,2"}) assertWithMessage(none).that(SerialId.parse(none)).isNull();
        assertThat(SerialId.groups()).hasLength(26);
        assertThat(SerialId.numbers()).hasLength(21);
        for (String g : SerialId.groups()) assertThat(SerialId.token(SerialId.group(g))).isEqualTo(g);
        for (String none : new String[] {null, "", "1", "aa"}) assertThat(SerialId.group(none)).isNull();
    }
}
