// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * What the gear key does (KeyReceiver): over the cover both presses open the old menu on the eye row (long press
 * never Android settings there); a long press elsewhere = the profile's long gear action (X50Menu.gearLong: the
 * game menu while game mode runs, else the fallback: the corner reset on the four-corner screen, else Android
 * settings); a short press closes the old menu when it is in front, else toggles the quick menu D.
 */
enum GearAction { NOTHING, COVER_MENU, LONG, CLOSE_OLD_MENU, QUICK_MENU }
