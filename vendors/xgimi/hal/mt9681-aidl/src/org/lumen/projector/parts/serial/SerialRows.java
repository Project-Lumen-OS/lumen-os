// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.audio.SoundSequences;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;
import org.lumen.xgimi.serial.SerialHal;
import org.lumen.xgimi.serial.SerialNames;
import org.lumen.xgimi.serial.SerialPage;

/** The page of the serial port (X50 Ultra, Ultra Max, TITAN: serial_port_control_state_diana), {@link SerialPage}. */
final class SerialRows extends Mt9681Rows {
    /** Called on the HAL thread after the switch went on: the event listener registers (SerialPort). */
    static volatile Runnable onEnabled;

    private final SerialPage serial;

    SerialRows(RowsEnv env, SerialHal hal) {
        super(env);
        serial = new SerialPage(hal, names(env.menu));
        reads(serial::show, FeatureId.SETTINGS_SERIAL);
        for (FeatureId f : SerialPage.ROWS) row(f, word -> word).sends(word -> write(f, word));
    }

    private boolean write(FeatureId f, String word) throws Exception {
        boolean took = serial.set(f, word);
        Runnable r = onEnabled;
        if (took && FeatureId.SERIAL_SWITCH == f && "on".equals(word) && r != null) r.run();
        return took;
    }

    static SerialNames names(ModelMenu menu) {
        return new SerialNames() {
            @Override public String picture(int number) { return menu.pictureToken(number); }

            @Override public int pictureNumber(String token) { return menu.pictureId(token); }

            @Override public String sound(int number) { return SoundSequences.MODES.word(number); }

            @Override public int soundNumber(String token) {
                Integer number = SoundSequences.MODES.number(token);
                return number == null ? -1 : number;
            }
        };
    }

    @Override public void reported(FeatureId feature, String value, Result r) {
        if (r != null && r.kind == ResultKind.DONE && has(FeatureId.SETTINGS_SERIAL)) serial.report(feature, value);
    }
}
