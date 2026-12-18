// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * A choice row that was stepped (LEFT / RIGHT, then the commit after a short delay) and the device's answer to it.
 *
 * Why (HB rig 2026-11-14, a tester): the output row listed "Bluetooth" while no Bluetooth output could be chosen, the HB
 * refused the step ("output bt: not offered now") and sent its real value back (Headphones) inside the step window, so
 * the row kept showing "Bluetooth" over the stored choice. Rule: on every answer that did not take the step (refused,
 * failed, not ready) the row forgets the step at once and shows the device's value; a done step or a question keeps it
 * until the read-back. Plain Java, host tested (test/ChoiceStepTest). Used by MenuController.after.
 */
public final class ChoiceStep {
    private ChoiceStep() {}

    /**
     * The rest after the last step of a pick that starts a long device action, before it is sent: the picture mode
     * (the vendor runs its whole picture chain) and the lens iris (a motor). Stock moves the iris once per pick: its
     * page only shows a tip while the focus moves and sends one SetIrisLevel on OK (newsettings
     * BottomHorizontalListCell$adapter$2, PictureViewModel picture_iris_ring_adjustment_CHILD; G0171, G0169 1.1.66).
     * Here the arrows pick, so the pick is the option the keys rest on. Sent after the usual rest (card slider 200 ms,
     * page row 500 ms) every stop of a calm sweep moved the motor: the vendor drives every fixed stop at the motor's
     * full speed with no ramp (DeviceApertureFpga.setApertureMode 0 puts MotorRunPPS back, setAperturePerMill isSync 0
     * does not wait) and a move of some 20 steps takes about 0.4 s on the X50 (live log, MotorRunPPS 2000), the RS30
     * Flagship runs at MotorRunPPS 1000 (its aperture.ini).
     */
    public static final long SLOW_COMMIT_MS = 700;

    /** The rest before a step of {@code feature} is sent, on its page row and on its card slider alike. */
    public static long commitMs(FeatureId feature, long usual) {
        return FeatureId.PICTURE_MODE == feature || FeatureId.PICTURE_IRIS == feature ? SLOW_COMMIT_MS : usual;
    }

    /** The stepped option is dropped and the row shows the device's value again. */
    public static boolean forget(ResultKind answer) {
        return answer == ResultKind.REFUSED || answer == ResultKind.FAILED || answer == ResultKind.NOT_READY;
    }

    /**
     * The option after one step of {@code dir} (-1 towards the first, 1 towards the last; Row swaps LEFT and RIGHT in a
     * right to left language) from {@code index} of {@code count} options. A value that is none of the options (-1)
     * steps to the first. At an end a list that {@code wraps} (options with no order of their own: colour space,
     * picture mode, gamma presets; profile features without "ordered") goes round, past the last the first and before
     * the first the last; an ordered list (levels, numbers, on and off) stays, as stock.
     */
    public static int next(int index, int count, int dir, boolean wraps) {
        if (count <= 0) return index;
        if (index < 0) return 0;
        int n = index + dir;
        if (n >= 0 && n < count) return n;
        return wraps ? (n + count) % count : index;
    }

    /** True when the choice row's arrow towards {@code dir} is drawn full (a key there changes the option), faint otherwise. */
    public static boolean arrow(int index, int count, int dir, boolean wraps) {
        return index >= 0 && next(index, count, dir, wraps) != index;
    }

    /**
     * True when this press may go round: a list that wraps, on a fresh press; the repeats of a held key stop at the end
     * of the list, so holding RIGHT rests on the last option instead of spinning through the list.
     */
    public static boolean round(boolean wraps, int repeatCount) {
        return wraps && repeatCount == 0;
    }
}
