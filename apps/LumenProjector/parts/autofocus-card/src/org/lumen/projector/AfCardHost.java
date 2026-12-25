// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.view.View;

/**
 * What the one autofocus card ({@link AfCardOverlay}) needs from the projector app that shows it: the vendor's three
 * focus status calls on the app's HAL thread, the card's window and the app's own screens around it. One port, so the
 * card, its timing and its key rules are the same code on every family: the HalController apps (Z9X, HB) answer
 * through ControllerAfCardHost, the MT9681 app (X50, TITAN, RS30, MIRA, AURA) through its HAL adapter (Mt9681AfCardHost).
 * Every method except the three sends runs on the main thread.
 */
public interface AfCardHost {
    /** The application context the card is drawn in. */
    Context appContext();

    /** Runs {@code r} on the app's HAL thread (the three sends run there). */
    void hal(Runnable r);

    /** sendFocusStatus(4): the card is on screen (stock AutoMaticFA AF_UI_OPEN). HAL thread. */
    void sendUiOpen() throws Exception;

    /** sendFocusStatus(5) then (3): a card that sent 4 went away (stock hideAutoMaticFaView). HAL thread. */
    void sendCardClosed() throws Exception;

    /** sendFocusStatus(3): the user stopped the autofocus on the card (stock newVontrolAf). HAL thread. */
    void sendStop() throws Exception;

    /** The user stopped the autofocus: the app's own "autofocus running" note ends now. */
    void noteAfEnded();

    /** The app's auto keystone screen is up: the vendor draws its own pattern then, no card over it. */
    boolean akActive();

    /** Another screen of the app took the display (a queued "after the card" action is dropped then). */
    boolean screenTaken();

    /**
     * Adds the full-screen card window (it takes the keys); false when the window could not be added. Default: the
     * card's own window ({@link AfCardWindow}), for an app without an overlay host.
     */
    default boolean addCard(View card, String title) { return AfCardWindow.add(appContext(), card, title); }

    /** Removes the card window. */
    default void removeCard(View card) { AfCardWindow.remove(appContext(), card); }

    /** Notification cards are held back while the card is up (the camera looks at the screen). */
    void holdNotices(boolean held);

    /** The quick panel the card closes, to bring back after it; null when there is none. */
    Runnable panelRestorer();

    /** The autofocus starts: the manual focus window closes (stock FocusUIV2). */
    void closeManualFocus();

    /** LEFT / RIGHT on the card: the manual focus window opens. */
    void openManualFocus(Context c);
}
