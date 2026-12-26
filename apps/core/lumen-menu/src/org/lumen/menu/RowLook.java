// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/** What the menu shows of a feature now, read from the values of the store: the same on its rows and on its tile. */
public final class RowLook {
    /** It is there now; the row of a feature that is not leaves its page. */
    public final boolean shown;
    /** It can be used now. False while nothing was read that it could change. */
    public final boolean open;
    /** The state of a switch, null for none and for one that was not read. */
    public final Boolean on;
    /** The value as text, null when it was not read. */
    public final String value;
    /** The value of a slider, null when it was not read. */
    public final Integer number;
    /** The projector was asked for the value and did not say it. A value that is still on its way is not failed. */
    public final boolean failed;

    private RowLook(boolean shown, boolean open, Boolean on, String value, Integer number, boolean failed) {
        this.shown = shown;
        this.open = open;
        this.on = on;
        this.value = value;
        this.number = number;
        this.failed = failed;
    }

    /** {@code now}: the values of the store, null before the first read and while the device does not answer. */
    public static RowLook of(FeatureId f, RowForm form, MenuState now) {
        String v = now == null ? null : now.get(f);
        boolean shown = now == null || !now.hidden(f), usable = now != null && !now.disabled(f);
        boolean failed = now != null && now.known(f) == Known.FAILED;
        switch (form) {
            case SWITCH: case MODES: {
                Boolean on = v == null ? null : RowForm.OFF.equals(v) ? Boolean.FALSE
                        : form == RowForm.MODES || "on".equals(v) ? Boolean.TRUE : null;      // any mode is on
                return new RowLook(shown, usable && on != null, on, v, null, failed);
            }
            case STEPS: case LIST: case RADIOS:
                return new RowLook(shown, usable && v != null, null, v, null, failed);
            case SLIDER: {
                Integer n = now == null ? null : now.number(f);
                return new RowLook(shown, usable && n != null, null, v, n, failed);
            }
            case OPENS:                                               // it opens before its value is there
                return new RowLook(shown, now == null || !now.disabled(f), null, v, null, false);
            default:
                return new RowLook(shown, true, null, v, null, form == RowForm.INFO && failed);
        }
    }
}
