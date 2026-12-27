// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.projector.hal.HdmiGmpf;
import org.lumen.projector.source.HdmiRules;
import org.lumen.projector.source.HdmiSequences;

import static org.lumen.projector.panel.MenuTokens.*;

/** eARC, and the rows of the HDMI input on the window: range, HDMI mode and aspect ratio, which the vendor keeps for that input, so they are read and written only there. */
final class Mt9681HdmiRows extends Mt9681Rows {
    private final HdmiGmpf hdmi;
    /** The last read found an HDMI input on the window (TV 4). */
    private boolean onHdmi;

    Mt9681HdmiRows(RowsEnv env) {
        super(env);
        hdmi = env.hdmi;
        toggle(FeatureId.SOUND_EARC).reads(hdmi::earc).sets(want -> {
            boolean now = HdmiSequences.earcSet(hdmi, want);
            env.main.execute(() -> host.earcChanged(now));
            return now;
        });
        reads(this::readInput, FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT);
        choice(FeatureId.HDMI_RANGE, RANGE)
                .reads(() -> onHdmi ? word(RANGE.word(hdmi.hdmiRange())) : null)
                .refuses(range -> noHdmi())
                .sets(range -> {
                    hdmi.hdmiRangeSet(range);
                    return hdmi.hdmiRange();
                });
        choice(FeatureId.HDMI_EDID, EDID)
                .reads(() -> onHdmi ? EDID.word(HdmiGmpf.EDID.row(hdmi.edidVersion())) : null)
                .refuses(row -> noHdmi())
                .sends(row -> HdmiSequences.edidSet(hdmi, row) == HdmiGmpf.EDID.wire(row));
        choice(FeatureId.PICTURE_ASPECT, ASPECT)
                .reads(() -> onHdmi ? word(ASPECT.word(hdmi.aspect())) : null)
                .refuses(ratio -> HdmiSequences.aspectGameRefused(picture.pictureMode(), hdmi.gameProp()) ? R_GAME : noHdmi())
                .sets(ratio -> HdmiSequences.aspectSet(hdmi, ratio));
    }

    /** HAL thread, after {@link #readRows}. */
    boolean onHdmi() { return onHdmi; }

    private void readInput(MenuState.Builder b) {
        try {
            onHdmi = HdmiRules.isHdmi(hdmi.currentInputSource());
        } catch (Exception e) {
            onHdmi = false;
        }
        if (!onHdmi) b.hide(FeatureId.HDMI_RANGE).hide(FeatureId.HDMI_EDID).hide(FeatureId.PICTURE_ASPECT);
    }

    private String noHdmi() throws Exception { return HdmiRules.isHdmi(hdmi.currentInputSource()) ? null : R_HDMI_ONLY; }
}
