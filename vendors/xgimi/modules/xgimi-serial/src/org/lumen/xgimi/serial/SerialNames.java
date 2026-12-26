// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.serial;

/** The numbers of the vendor for the picture and sound modes of this projector, which the port speaks. */
public interface SerialNames {
    /** The option of the menu for a number, null for one that this model does not have. */
    String picture(int number);

    /** The number of an option, -1 for one without. */
    int pictureNumber(String token);

    String sound(int number);

    int soundNumber(String token);
}
