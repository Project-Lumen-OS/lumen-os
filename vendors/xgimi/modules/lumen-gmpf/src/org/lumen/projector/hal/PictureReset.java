// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/**
 * The arguments of ResetPictureToDefault that a stock sends, no other ones. The Z9X HB adds the three reset buttons of the dapengse tree
 * (newsettings PictureViewModel.postAction): two_point_white_balance_reset_btn, eleven_point_white_balance_reset_btn and
 * image_mode_custom_color_correction_reset. Which of them a projector takes is in its GmpfRules.
 */
public enum PictureReset {
    BASIC(0, 0, 1), PROFESSIONAL(0, 0, 2), ALL(0, -8, 0),
    WB_2_POINT(0, 0, 458752), WB_11_POINT(0, 0, 393216), COLOR_CORRECTION(0, 0, 851968);
    final int a, b, c;
    PictureReset(int a, int b, int c) { this.a = a; this.b = b; this.c = c; }
}
