// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.panel.MenuTokens;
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
    }

    static SerialNames names(ModelMenu menu) {
        return new SerialNames() {
            @Override public String picture(int number) { return menu.pictureToken(number); }

            @Override public int pictureNumber(String token) { return menu.pictureId(token); }

            @Override public String sound(int number) { return MenuTokens.soundToken(number); }

            @Override public int soundNumber(String token) { return MenuTokens.soundValue(token); }
        };
    }

    @Override public void readRows(MenuState.Builder b) {
        if (features.contains(FeatureId.SETTINGS_SERIAL)) serial.show(b);
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        if (!features.contains(FeatureId.SETTINGS_SERIAL)) return null;
        Boolean took = serial.set(feature, value);
        if (took == null) return null;
        Runnable r = onEnabled;
        if (took && FeatureId.SERIAL_SWITCH == feature && "on".equals(value) && r != null) r.run();
        return check(took);
    }

    @Override public void reported(FeatureId feature, String value, Result r) {
        if (r != null && r.kind == ResultKind.DONE && features.contains(FeatureId.SETTINGS_SERIAL)) serial.report(feature, value);
    }
}
