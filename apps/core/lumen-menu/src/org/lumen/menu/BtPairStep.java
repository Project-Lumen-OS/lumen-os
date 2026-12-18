// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.Locale;

/**
 * A Bluetooth pairing request that comes while a panel of ours is on screen.
 *
 * <p>Why (a tester, Z9X HB beta38): pairing headphones from the menu's Add more devices page opened Android's Pair /
 * Cancel prompt (TvSettings BluetoothPairingDialog) BEHIND the menu window, which keeps the focus; three BACKs, and the
 * All settings window still covered the right third where the prompt's buttons are. The stock firmware answers the request in
 * its own window (newsettings BluPairRequestReceiver -> BluInputPairDialog / BluetoothDevicesPairDialog on the Z9X and
 * the HB, after closing the other system windows), so the menu does the same: the request becomes a page of the menu
 * and the broadcast stops there (Android 14 sends ACTION_PAIRING_REQUEST ordered, BondStateMachine.sendDisplayPinIntent).
 * A code typed on the projector (PIN or passkey entry) stays with Android's prompt and its keyboard: our panel closes so
 * that prompt is in front with the keys. Any other panel of ours (game menu, power menu, brightness bar) closes for
 * Android's prompt too.
 *
 * <p>What each variant shows and sends is the base's own prompt (TvSettings BluetoothPairingDialog.onCreate, onPair,
 * onPause of the Lineage 21 base): numeric comparison shows the six digits with Pair and Cancel, consent Pair and
 * Cancel, Pair answers {@code setPairingConfirmation(true)} (out of band consent: nothing); a passkey to type on the
 * device is confirmed when shown, a PIN to type on it is sent when shown, both with Cancel only; Cancel, BACK and
 * leaving the page before Pair cancel the bond process; the page closes when the bond is made or dropped.
 *
 * <p>Android-free (host test test/BtPairStepTest, pages pinned in test/snapshots/bt/bt_pair.txt); the menu's
 * org.lumen.projector.panel.BtPairing gives it the request and does what it answers.
 */
public final class BtPairStep {
    private BtPairStep() {}

    // android.bluetooth.BluetoothDevice values (Android 14; PAIRING_VARIANT_OOB_CONSENT is hidden there)
    public static final int PIN = 0, PASSKEY = 1, PASSKEY_CONFIRMATION = 2, CONSENT = 3, DISPLAY_PASSKEY = 4,
            DISPLAY_PIN = 5, OOB_CONSENT = 6;
    /** BluetoothDevice.ERROR: no pairing key in the request. */
    public static final int ERROR = Integer.MIN_VALUE;
    /** BluetoothDevice.BOND_NONE, BOND_BONDING, BOND_BONDED. */
    public static final int NONE = 10, BONDING = 11, BONDED = 12;

    /** Where a request goes. */
    public enum Way {
        /** left as it is: nothing of ours covers Android's prompt, or the base's prompt shows nothing for it either */
        SYSTEM,
        /** the menu's own page; the broadcast stops here, so no prompt opens behind the menu */
        MENU,
        /** Android's prompt takes it: our panel closes so the prompt is in front and has the keys */
        CLOSE_PANEL
    }

    /** What the page shows under its title. */
    public enum Text { NONE, CHECK_CODE, TYPE_CODE }

    /** What the page sends to the stack. */
    public enum Send { NOTHING, CONFIRM, PIN }

    /** The page of one request. */
    public static final class Plan {
        public final int variant;
        /** the code the page shows, "" none: six digits for a passkey, four for a PIN (the base's prompt) */
        public final String code;
        public final Text text;
        /** Pair and Cancel; false: Cancel only (the device takes the code, the page waits for the bond) */
        public final boolean pairRow;
        /** sent once when the page shows */
        public final Send onShow;
        /** sent on Pair */
        public final Send onPair;

        Plan(int variant, String code, Text text, boolean pairRow, Send onShow, Send onPair) {
            this.variant = variant;
            this.code = code;
            this.text = text;
            this.pairRow = pairRow;
            this.onShow = onShow;
            this.onPair = onPair;
        }
    }

    /**
     * The page of {@code variant} with {@code key} (EXTRA_PAIRING_KEY, {@link #ERROR} when absent); null when the menu
     * shows none: a code to type on the projector, a code the request lacks, a variant the base does not know.
     */
    public static Plan plan(int variant, int key) {
        switch (variant) {
            case PASSKEY_CONFIRMATION:
                return key == ERROR ? null : new Plan(variant, digits(key, 6), Text.CHECK_CODE, true, Send.NOTHING, Send.CONFIRM);
            case CONSENT:
                return new Plan(variant, "", Text.NONE, true, Send.NOTHING, Send.CONFIRM);
            case OOB_CONSENT:
                return new Plan(variant, "", Text.NONE, true, Send.NOTHING, Send.NOTHING);
            case DISPLAY_PASSKEY:
                return key == ERROR ? null : new Plan(variant, digits(key, 6), Text.TYPE_CODE, false, Send.CONFIRM, Send.NOTHING);
            case DISPLAY_PIN:
                return key == ERROR ? null : new Plan(variant, digits(key, 4), Text.TYPE_CODE, false, Send.PIN, Send.NOTHING);
            default:
                return null;
        }
    }

    /** A code typed on the projector: Android's prompt with its keyboard takes it (TvSettings createUserEntryDialog). */
    private static boolean typedHere(int variant) {
        return variant == PIN || variant == PASSKEY;
    }

    /**
     * Where a request goes: the menu's page while the menu is shown, our panel closed when Android's prompt must take
     * it while the menu or {@code otherPanelShown} (another panel of ours) covers the screen, else left as it is.
     */
    public static Way way(boolean menuShown, boolean otherPanelShown, int variant, int key) {
        if (menuShown && plan(variant, key) != null) return Way.MENU;
        if (!menuShown && !otherPanelShown) return Way.SYSTEM;
        return typedHere(variant) || plan(variant, key) != null ? Way.CLOSE_PANEL : Way.SYSTEM;
    }

    private static String digits(int key, int n) {
        return String.format(Locale.US, "%0" + n + "d", key);
    }

    /** The stack calls of one request (BluetoothDevice, system APIs of a privileged app). */
    public interface Bond {
        /** setPairingConfirmation(true) */
        void confirm();

        /** setPin(the code) */
        void pin(String code);

        /** cancelBondProcess() */
        void cancel();
    }

    /** One request on the menu's page: what Pair, Cancel, leaving the page and the stack's end send. */
    public static final class Pending {
        public final String address;
        public final Plan plan;
        private boolean shownSent, answered, done;

        public Pending(String address, Plan plan) {
            this.address = address;
            this.plan = plan;
        }

        /** Pair or Cancel was pressed, or the stack ended it: leaving the page sends nothing more. */
        public boolean answered() { return answered || done; }

        /** The page came on screen: a display variant answers once now. */
        public void shown(Bond b) {
            if (shownSent || done) return;
            shownSent = true;
            if (plan.onShow == Send.CONFIRM) b.confirm();
            else if (plan.onShow == Send.PIN) b.pin(plan.code);
        }

        /** Pair; true when the page closes now (a page without Pair takes none). */
        public boolean pair(Bond b) {
            if (!plan.pairRow || answered()) return false;
            answered = true;
            if (plan.onPair == Send.CONFIRM) b.confirm();
            return true;
        }

        /** Cancel or BACK: the bond process is cancelled once. */
        public void cancel(Bond b) {
            if (answered()) return;
            done = true;
            b.cancel();
        }

        /** The page left the screen (panel closed, HOME, auto-hide, a page over it): unanswered = cancelled. */
        public void left(Bond b) {
            cancel(b);
        }

        /** The stack's bond state of {@code addr}: made or dropped ends this request (the page closes, nothing sent). */
        public boolean ends(String addr, int bondState) {
            if (done || addr == null || !addr.equals(address) || bondState == BONDING) return false;
            done = true;
            return true;
        }

        /**
         * A new request of {@code addr} replaces this page: the same device asks again (nothing to cancel, true), another
         * device leaves this one open until its page goes (cancelled then, false).
         */
        public boolean replacedBy(String addr) {
            if (addr == null || !addr.equals(address)) return false;
            done = true;
            return true;
        }
    }

    /** One line per request kind for the snapshot: where it goes and what its page shows and sends. */
    public static String describe(int variant, int key) {
        Plan p = plan(variant, key);
        String head = "variant " + variant + " key " + (key == ERROR ? "-" : String.valueOf(key))
                + ": menu " + way(true, false, variant, key) + ", other panel " + way(false, true, variant, key)
                + ", none " + way(false, false, variant, key);
        if (p == null) return head + ", no page";
        return head + ", page code '" + p.code + "' text " + p.text + " rows " + (p.pairRow ? "PAIR CANCEL" : "CANCEL")
                + " focus " + (p.pairRow ? "PAIR" : "CANCEL") + " on show " + p.onShow + " on pair " + p.onPair;
    }
}
