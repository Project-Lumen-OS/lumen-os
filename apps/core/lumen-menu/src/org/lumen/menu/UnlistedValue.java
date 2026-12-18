// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * The text of a choice row whose value is not one of the options it lists. TITAN Noir Max user, beta25: the picture
 * mode row of the professional settings and the bar of a remote key given that row said "..." while the game mode ran:
 * the vendor's game picture (token GamePicture.GAME_TOKEN "game", read by every family's adapter) is no option of the
 * picture mode list, so the row had no selected option and no placeholder. Now: the device's placeholder first, else
 * the value's own label when the menu has one (MenuLabels picture.mode|game, a runtime label), else nothing (the
 * row's dash, a raw token is never shown). One rule for every family: MenuController hands it to the row, and the
 * professional page and ProBar (PageAccess.choiceLabel) read the row. Plain Java.
 */
public final class UnlistedValue {
    private UnlistedValue() {}

    /**
     * True when the row shows the label of {@code value}: no placeholder of the device, a value read, not among the
     * options listed ({@code listed} false) and a label of the menu for it ({@code labelled}).
     */
    public static boolean showsLabel(String devicePlaceholder, String value, boolean listed, boolean labelled) {
        return devicePlaceholder == null && value != null && !listed && labelled;
    }
}
