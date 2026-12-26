// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.hdmi.EdidModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.source.HdmiHal;
import org.lumen.projector.source.HdmiRules;
import org.lumen.projector.source.HdmiSequences;

import static org.lumen.menu.utils.MenuValues.indexOf;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.*;

/** The rows of the HDMI input on the window: range, HDMI mode and aspect ratio, read and written only there. */
public final class Mt9681HdmiRows extends Mt9681Rows {
    Mt9681HdmiRows(RowsEnv env) { super(env); }

    /** The last {@link #readRows} pass found an HDMI input on the window (TV 4). */
    private boolean onHdmi;

    /** HAL thread, after {@link #readRows}. */
    boolean onHdmi() { return onHdmi; }

    public void readRows(MenuState.Builder b) {
        try {
            onHdmi = HdmiRules.isHdmi(hdmi.currentInputSource());
        } catch (Exception e) {
            onHdmi = false;
        }
        if (!onHdmi) {                                                  // the vendor keeps them for the input on the window
            b.hide(FeatureId.HDMI_RANGE).hide(FeatureId.HDMI_EDID).hide(FeatureId.PICTURE_ASPECT);
            return;
        }
        read(b, x -> {
            int r = hdmi.hdmiRange();
            x.put(FeatureId.HDMI_RANGE, r >= 0 && r < RANGE_TOKENS.length ? RANGE_TOKENS[r] : "");
        });
        read(b, x -> x.put(FeatureId.HDMI_EDID, HdmiHal.EDID.row(hdmi.edidVersion()) == EdidModes.ENHANCED ? EDID_20 : EDID_14));
        if (features.contains(FeatureId.PICTURE_ASPECT)) {
            read(b, x -> x.put(FeatureId.PICTURE_ASPECT, word(aspectToken(HdmiSequences.aspectRead(hdmi)))));
        }
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        switch (feature) {
            case HDMI_RANGE: {
                int r = indexOf(RANGE_TOKENS, value);
                if (r < 0) throw new IllegalArgumentException("range " + value);
                HdmiSequences.needHdmi(hdmi);
                hdmi.hdmiRangeSet(r);
                return check(hdmi.hdmiRange() == r);
            }
            case HDMI_EDID: {
                int row = EDID_20.equals(value) ? EdidModes.ENHANCED : EDID_14.equals(value) ? EdidModes.COMPATIBLE : -1;
                if (row < 0) throw new IllegalArgumentException("edid " + value);
                return check(HdmiSequences.edidSet(hdmi, row) == HdmiHal.EDID.wire(row));
            }
            case PICTURE_ASPECT: {
                int v = aspectValue(value);
                if (v < 0) throw new IllegalArgumentException("aspect " + value);
                if (HdmiSequences.aspectGameRefused(page.pictureMode(), hdmi.gameProp())) return Result.refused(R_GAME, readNow());
                return check(HdmiSequences.aspectSet(hdmi, v) == v);
            }
            default:
                return null;
        }
    }

    /** The picture.aspect token of a 36 value, null for a value the stock row does not offer. */
    public static String aspectToken(int v) {
        for (int i = 0; i < ASPECT_VALUES.length; i++) if (ASPECT_VALUES[i] == v) return ASPECT_TOKENS[i];
        return null;
    }

    /** The 35 value of a picture.aspect token, -1 when unknown. */
    static int aspectValue(String token) {
        int i = indexOf(ASPECT_TOKENS, token);
        return i < 0 ? -1 : ASPECT_VALUES[i];
    }
}
