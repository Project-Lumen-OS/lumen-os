// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/** Facts about a feature that are the same on every model, written once beside its id ({@link FeatureId}). */
public enum Trait implements Fact {
    /** the app keeps it itself, no device adapter has a part in it: a setting, an info row, a page or an action ({@link ValueSource}) */
    OWN,
    /** as {@link #OWN}, but a module of the app keeps it, on the models whose app has the module (the screensaver, the consoles) */
    MODULE,
    /** the menu opens this screen itself, no device adapter has a part in it */
    OWN_SCREEN,
    /** every projector has it, no profile names it */
    EVERY_MODEL,
    /** no place in All settings, the quick menu editor offers it */
    QUICK_ONLY,
    /** never reached from outside the projector (network, Store modules, serial port) */
    LOCAL_ONLY,
    /** only the menu's own window can serve it: a page of the menu, a name to type */
    WINDOW,
    /** the professional settings page of the picture */
    PRO_PAGE,
    /** a small screen over the menu, which steps aside and is back after it (the stock text dialogs) */
    OVER_MENU,
    /** the menu closes first and the feature acts when it is gone (it shows its own overlay or leaves the menu) */
    CLOSE_FIRST,
    /** it leaves the menu for another app or screen: refused while the first-run setup runs */
    SETUP_GATED,
    /** choosing the value that is set already does nothing */
    SKIP_SAME,
    /** a choice shown as radio rows on its page, not as a stepping row */
    INLINE_RADIO,
    /** a switch under which the device can say something ({@link MenuState#note}), as under every choice */
    NOTED
}
