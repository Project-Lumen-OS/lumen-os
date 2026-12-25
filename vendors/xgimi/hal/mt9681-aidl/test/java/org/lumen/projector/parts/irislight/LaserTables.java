// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The laser tables of a made-up unit in the shape that the vendor gives them, and its aperture.ini with three zoom segments. Each stop of the
 * iris has a level from which on it would be brighter than the stock light there.
 */
final class LaserTables {
    static final String[] ZOOMS = {"0", "1200", "1500"};
    private static final int[] MODES = {0, 16, 24};
    private static final String NAME = "wbElecsEN_LENS_THREE_SEG_iris0LvL";

    private LaserTables() {}

    /** The file of f/5.5 or f/7 in one zoom segment: the iris steps are made up too. */
    static String name(String zoom, int iris) { return NAME + zoom + (iris == IrisLight.F5_5 ? "_iris1LvL3_iris2LvL21.json" : "_iris1LvL0_iris2LvL31.json"); }

    /** The name that the units of the RS30 Flagship line have for the same table. */
    static String perMille(String zoom, int iris) { return NAME + zoom + (iris == IrisLight.F5_5 ? "_iris1LvL400.json" : "_iris1LvL200.json"); }

    /** A whole unit in {@code dir}, whose light may go up to {@code top55} at f/5.5 and {@code top70} at f/7. */
    static File unit(Path dir, int top55, int top70) {
        aperture(dir);
        for (String zoom : ZOOMS) {
            write(dir, name(zoom, IrisLight.F5_5), file(table(top55)));
            write(dir, name(zoom, IrisLight.F7), file(table(top70)));
        }
        write(dir, UnitLaserTables.DONE, "ok\n");
        return dir.toFile();
    }

    static void aperture(Path dir) {
        StringBuilder b = new StringBuilder("[APERTURE]\naperturePerMillCurve = {1000, 800, 600, 400, 200};\n");
        for (int i = 0; i < ZOOMS.length; i++) {
            b.append("apertureOnZoomRatio_").append(i + 1).append(" = ").append(Integer.parseInt(ZOOMS[i]) / 1000.0).append(";\n")
                    .append("apertureStepIris1CurveZoomSeg_").append(i + 1).append(" = {30, 12, 7, 3, 0};\n")
                    .append("apertureStepIris2CurveZoomSeg_").append(i + 1).append(" = {0, 5, 9, 21, 31};\n");
        }
        write(dir, UnitLaserTables.APERTURE, b.toString());
    }

    /** Eleven levels of red, green and blue: 0, then ten that rise, but for the last one, which is the stock light between {@code top} and the next. */
    static int[][] table(int top) {
        int[][] t = new int[11][];
        for (int level = 0; level <= 10; level++) t[level] = currents(level * 20 + 100);
        t[10] = currents(top * 20 + 110);
        return t;
    }

    static int[] currents(int red) { return new int[] {red, red + 1, red + 2}; }

    /** One file: the same table for each mode of the light and for two kinds of white. */
    static String file(int[][] table) {
        StringBuilder b = new StringBuilder("{\"electricTablesMap\":{\"0\":{\"0\":{");
        for (int m : MODES) {
            b.append(m == MODES[0] ? "" : ",").append('"').append(m).append("\":{\"0\":").append(entries(table)).append(",\"1\":").append(entries(table)).append('}');
        }
        return b.append("}}}}").toString();
    }

    private static String entries(int[][] table) {
        StringBuilder b = new StringBuilder("[");
        for (int[] e : table) {
            b.append(b.length() == 1 ? "" : ",").append("{\"luminance\":0.5,\"electric\":{\"s16R\":").append(e[0]).append(",\"s16G\":").append(e[1]).append(",\"s16B\":").append(e[2])
                    .append(",\"s16C\":0,\"s16R_2nd\":0,\"s16G_2nd\":0,\"s16B_2nd\":0,\"s16C_2nd\":0}}");
        }
        return b.append(']').toString();
    }

    static void write(Path dir, String name, String text) {
        try {
            Files.writeString(dir.resolve(name), text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
