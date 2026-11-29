// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

/**
 * A text role of the theme ({@link Theme.Text}): its size in design px, its Inter weight, its line height and its
 * letter spacing. Immutable; {@link Ui#text}, {@link Ui#textSp} and {@link Ui#paint} apply all four.
 */
public final class TextStyle {
    @ThemeDimen public final int size;
    @ThemeWeight public final int weight;
    /** Line height as a multiple of the font's own line ({@code setLineSpacing(0, line)}); 0 = the font's own. */
    @ThemeScale public final float line;
    /** Letter spacing in em ({@code setLetterSpacing}); 0 = none. */
    @ThemeScale public final float tracking;
    /** Inter's optical size when it is not the text size (a face shared by several sizes); 0 = the text size. */
    @ThemeDimen public final int opsz;

    public TextStyle(@ThemeDimen int size, @ThemeWeight int weight) {
        this(size, weight, 0f, 0f, 0);
    }

    public TextStyle(@ThemeDimen int size, @ThemeWeight int weight, @ThemeScale float line, @ThemeScale float tracking) {
        this(size, weight, line, tracking, 0);
    }

    public TextStyle(@ThemeDimen int size, @ThemeWeight int weight, @ThemeScale float line, @ThemeScale float tracking,
                     @ThemeDimen int opsz) {
        this.size = size;
        this.weight = weight;
        this.line = line;
        this.tracking = tracking;
        this.opsz = opsz;
    }

    /**
     * The line height multiplier to hand to {@code setLineSpacing(0, x)} (a TextView or a StaticLayout): {@link #line},
     * or 1 (the font's own line) when the role names none. Never pass {@link #line} itself: 0 would put every line of a
     * wrapped text on top of the one before.
     */
    public float lineSpacing() {
        return line != 0f ? line : 1f;
    }

    /** The optical size Inter takes for this role (design px). */
    public int opticalSize() {
        return opsz != 0 ? opsz : size;
    }

    /**
     * A design size in sp on a screen with {@code scale} real px per design px ({@link Ui#scale}) and the given display
     * density: the real px over the density. Android then applies the user's text size to it as to any sp size, and at
     * font scale 1 it gives exactly the real px of {@link Ui#text}.
     */
    public static float sp(@ThemeDimen float design, float scale, float density) {
        return design * scale / density;
    }

    @Override
    public String toString() {
        return size + "px/" + weight + (line != 0f ? "/line " + line : "") + (tracking != 0f ? "/track " + tracking : "")
                + (opsz != 0 ? "/opsz " + opsz : "");
    }
}
