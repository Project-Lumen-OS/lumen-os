// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * The window for somebody near the lens, while the vendor itself holds its light down ({@link PersonCard}). It protects
 * nobody, it tells why the picture is gone. So it is translucent for Android, though it draws black everywhere: the app below
 * is paused and not stopped, and an HDMI input does not lose its signal each time somebody walks past.
 */
public final class PersonActivity extends CoverWindow {
    @Override CoverState kind() {
        return CoverState.PERSON;
    }

    @Override String text() {
        return getString(R.string.lumen_eye_person);
    }
}
