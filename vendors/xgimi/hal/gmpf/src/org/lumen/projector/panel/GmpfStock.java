// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.game.GameSteps;

import java.util.Set;

/**
 * What the stock of one gmpf family makes different in the common menu ({@link GmpfRules}): the rows that a unit has, its
 * refusals and questions, and how a row looks. Each family has one, plain Java; where the calls differ too, the family's own
 * rows do ({@link GmpfOwnRows}).
 */
interface GmpfStock {
    /** The rows that this unit has. */
    Set<FeatureId> features();

    /** The speeds of the game mode. */
    GmpfTables.Table speeds();

    /** The speed that a vendor's answer is shown as: some values are left over from other builds. */
    default Integer speedShown(Integer option) { return option; }

    /** The items of the game menu and the calls around a new speed. */
    GameSteps gameSteps();

    /** Top speed asks first while the keystone is not the full frame, which it takes the picture back to. */
    default boolean asksTopSpeed() { return false; }

    /** The stock's pages of picture settings, whose rows close together (PictureSettingsRule). */
    PictureSettingsRule.Layout picturePages();

    /**
     * The value of a list whose vendor's answer was read and is none of its options: "" keeps the list open with nothing
     * marked, null closes it.
     */
    String unlisted();

    /** The text of the colour temperature while the picture mode Office holds it (a string resource), or null. */
    default String officeColorTemp() { return null; }

    /** The speed is a row of the game mode On, the automatic switch one of Auto; else both are there with either. */
    default boolean gameRowsByMode() { return false; }

    /** The row of the sound mode says which table AI uses now, and a sound mode or an output just chosen is told in a note. */
    default boolean tellsSound() { return false; }

    /** An HDR signal has no colour optimisation, no local and no dynamic contrast. */
    default boolean hdrHides() { return false; }

    /** An HLG signal is offered the curve ST 2084 beside its own. */
    default boolean hlgTakesPq() { return false; }

    /** The vendor changes the colour space in this picture mode, null for one that was not read. */
    default boolean colorSpaceIn(Integer pictureMode) { return true; }

    /** The page of the white balance says which input and signal its values belong to. */
    default boolean namesInput() { return false; }

    /** Reset picture settings takes the professional ones along. */
    default boolean resetsProfessional() { return false; }

    /** A game at top speed holds the keystone, the zoom and the restore of the picture; else their own screens decide. */
    default boolean topSpeedHoldsKeystone() { return false; }

    /** The line at the end of the page General (a string resource), or null. */
    default String footer() { return null; }

    /**
     * Why {@code f} does not take {@code value} now (null: a step or a page), before anything moves; null when it does.
     * {@code in}: the values shown, null when nothing was read.
     */
    Note refusal(FeatureId f, String value, Snapshot in);

    /** Why the page of the game mode does not open now, or null. */
    Note gamePage(Snapshot in);

    /** The stock's question before a change or an action, or null. */
    Confirm question(FeatureId f, String value);
}
