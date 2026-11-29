// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

/** A text role of the theme ({@link Theme.Text}): its size in design px and its Inter weight. Immutable. */
public final class TextStyle {
    @ThemeDimen public final int size;
    @ThemeWeight public final int weight;

    public TextStyle(@ThemeDimen int size, @ThemeWeight int weight) {
        this.size = size;
        this.weight = weight;
    }

    @Override
    public String toString() { return size + "px/" + weight; }
}
