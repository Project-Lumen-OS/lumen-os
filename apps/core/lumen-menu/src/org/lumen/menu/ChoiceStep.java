// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/** How long the keys rest on an option before it is sent (RowBinder): the arrows of a row pick by themselves, so the pick is where they rest. */
public final class ChoiceStep {
    private ChoiceStep() {}

    /**
     * The rest after the last step of a pick that starts a long device action, before it is sent: the picture mode
     * (the vendor runs its whole picture chain) and the lens iris (a motor). Stock moves the iris once per pick: its
     * page only shows a tip while the focus moves and sends one SetIrisLevel on OK (newsettings
     * BottomHorizontalListCell$adapter$2, PictureViewModel picture_iris_ring_adjustment_CHILD).
     * Sent after the usual rest (card slider 200 ms,
     * page row 500 ms) every stop of a calm sweep moved the motor: the vendor drives every fixed stop at the motor's
     * full speed with no ramp (DeviceApertureFpga.setApertureMode 0 puts MotorRunPPS back, setAperturePerMill isSync 0
     * does not wait) and a move of some 20 steps takes about 0.4 s on one model (MotorRunPPS 2000), the
     * Flagship runs at MotorRunPPS 1000 (its aperture.ini).
     */
    public static final long SLOW_COMMIT_MS = 700;

    /** The rest before a step of {@code feature} is sent, on its page row and on its card slider alike. */
    public static long commitMs(FeatureId feature, long usual) {
        if (FeatureId.THEME == feature) return 0;                // nothing starts but new colours, and they are the answer to the press
        return FeatureId.PICTURE_MODE == feature || FeatureId.PICTURE_IRIS == feature ? SLOW_COMMIT_MS : usual;
    }
}
