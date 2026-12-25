// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The projector's own autofocus tips, plain Java (host test: test/aftips). Stock: SystemUI focus/unfelt
 * AutoFocusingTipsHelper and AutoFocusingTipsDialog (X50 firmware SystemUI_release_838), fed by focus event 336 that
 * the vendor's autofocus library (AF2_Process::autoFocusUiCtrl) sends with {"imgID", "cmd", "dust_percent"} on the
 * models whose stock Autofocus.ini [AF_UI_CONFIG] has noPicAFUIType = 1 (the autofocus without a test
 * picture). cmd 1 shows the tips (imgID 1: the blue pill "Auto focus in progress" at the bottom, imgID 0: no pill; any
 * other image: nothing), cmd 2 sets the black layer of the tips on screen, cmd 0 takes them away; dust_percent 0..100
 * is that layer's opacity. Stock cancels the tips itself 30 s after a show. A value that does not parse does nothing.
 */
public final class AfTips {
    /** The focus event type of the tips. */
    public static final int EVENT = 336;
    public static final int CMD_CANCEL = 0, CMD_SHOW = 1, CMD_ALPHA = 2;
    public static final int IMG_NONE = 0, IMG_AUTO_FOCUS = 1;
    /** Stock AutoFocusingTipsDialog.updateAutoCancelMessage. */
    public static final long AUTO_CANCEL_MS = 30_000;
    /**
     * Lumen starts an autofocus on such a model (the focus key, the menu row, the home panel tile): the pill at once for
     * this long, so the press answers at once; the projector's own 336 then keep it (a show: 30 s) or take it away.
     */
    public static final long STARTED_MS = 3_000;
    /** Stock AutoFocusingTipsDialog.PILL_BACKGROUND_COLOR (-12160769). */
    public static final int PILL_COLOR = 0xFF4670FF;          // theme: stock AutoFocusingTipsDialog pill colour
    /** Stock sizes in design px (1920 x 1080): the pill's padding left, top, right, bottom. */
    public static final int PAD_L = 45, PAD_T = 30, PAD_R = 40, PAD_B = 30;   // theme: stock tipsCell padding
    /** The icon (33 x 33, tinted white), the gap to the text, the text's width (Theme.Text.AF_TIPS: 32, medium). */
    public static final int ICON = 33, GAP = 12, TEXT_MAX_W = 1080;   // theme: stock tips logo and text
    /** The pill's distance from the bottom edge, its corner (fully round). */
    public static final int BOTTOM = 56, CORNER = 100;        // theme: stock tipsCell margin and ColorComponent corner

    private static final Pattern CMD = field("cmd"), IMG = field("imgID"), DUST = field("dust_percent");

    private AfTips() {}

    /** What one focus event does to the tips. */
    public static final class Step {
        public enum Kind { NONE, SHOW, ALPHA, CANCEL }

        public static final Step NONE = new Step(Kind.NONE, false, 0);
        public final Kind kind;
        /** SHOW: the pill (imgID 1) or the layer alone (imgID 0). */
        public final boolean pill;
        /** SHOW and ALPHA: the black layer's alpha 0..255, stock (coerceIn(dust_percent, 0, 100) * 255) / 100. */
        public final int alpha;

        Step(Kind kind, boolean pill, int alpha) {
            this.kind = kind;
            this.pill = pill;
            this.alpha = alpha;
        }

        @Override public String toString() {
            return kind + (kind == Kind.SHOW ? (pill ? " pill" : " layer") + " alpha " + alpha
                    : kind == Kind.ALPHA ? " " + alpha : "");
        }
    }

    /** The step of focus event {@code type} with {@code value}; {@link Step#NONE} for every other event. */
    public static Step step(int type, String value) {
        if (type != EVENT || value == null) return Step.NONE;
        Integer cmd = number(CMD, value);
        if (cmd == null) return Step.NONE;
        Integer dust = number(DUST, value);
        int alpha = alpha(dust == null ? 0 : dust);
        switch (cmd) {
            case CMD_SHOW: {
                Integer img = number(IMG, value);
                if (img == null || (img != IMG_NONE && img != IMG_AUTO_FOCUS)) return Step.NONE;
                return new Step(Step.Kind.SHOW, img == IMG_AUTO_FOCUS, alpha);
            }
            case CMD_ALPHA:
                return new Step(Step.Kind.ALPHA, false, alpha);
            case CMD_CANCEL:
                return new Step(Step.Kind.CANCEL, false, 0);
            default:
                return Step.NONE;
        }
    }

    /** Stock changeBackgroundAlpha: percent 0..100 (clamped) to an alpha 0..255, integer division. */
    public static int alpha(int percent) {
        return Math.max(0, Math.min(100, percent)) * 255 / 100;
    }

    private static Pattern field(String name) {
        return Pattern.compile("\"" + name + "\"\\s*:\\s*\"?(-?\\d{1,9})\"?");
    }

    private static Integer number(Pattern p, String json) {
        Matcher m = p.matcher(json);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }
}
