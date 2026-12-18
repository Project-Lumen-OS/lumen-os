// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/** Colour temperature = DLP lumens mode (IGmpf 174 / 175, stock action brightness.image_mode.3_color_temp). The Z9X
 * map image_mode_3_color_temp_dapeng lists ONLY 16 and 17 (7/8/15 are max/min/test, FS 3.4); the RS 20 and T10 map
 * image_mode_3_color_temp adds Colour temp 2 = 0 (newsettings release_838 res/T3.json of the RS 20 v1.6.55 system and
 * the T10 v1.6.3 package). A line lists the ones its stock map has (menu.json picture.color_temp options).
 *
 * <p>The values of GmpfClient of the HIDL line (each device app has its own value list of this name).
 */
public enum ColorTemp {
    D65(16), COLOR_TEMP_1(17), COLOR_TEMP_2(0);
    public final int wire;
    ColorTemp(int v) { wire = v; }
}
