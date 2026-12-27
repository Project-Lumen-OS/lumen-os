// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * BtPairStep: a request to pair that comes while a panel of ours is on screen. Android's own prompt once opened behind the menu. The menu
 * answers it on a page of its own as the stock does in its window, with what the prompt of the base shows and sends (TvSettings
 * BluetoothPairingDialog). A code that has to be typed goes to Android's prompt with our panel closed.
 */
final class BtPairStepTest {
    /** What the stack was told, in order (the menu's BluetoothDevice calls). */
    static final class Calls implements BtPairStep.Bond {
        final List<String> log = new ArrayList<>();
        @Override public void confirm() { log.add("confirm"); }
        @Override public void pin(String code) { log.add("pin " + code); }
        @Override public void cancel() { log.add("cancel"); }
        @Override public String toString() { return String.join(",", log); }
    }

    /** Where a request goes: never behind a panel of ours. */
    @Test void aRequestNeverOpensBehindAPanelOfOurs() {
        // the bug: the menu on screen, headphones ask for consent: the menu's page, the broadcast stops there
        assertWithMessage("menu shown, consent: the menu's page")
                .that(BtPairStep.way(true, false, BtPairStep.CONSENT, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.MENU);
        assertWithMessage("menu shown, numeric comparison: the menu's page")
                .that(BtPairStep.way(true, false, BtPairStep.PASSKEY_CONFIRMATION, 123456)).isEqualTo(BtPairStep.Way.MENU);
        assertWithMessage("menu shown, a passkey to type on a keyboard: the menu's page")
                .that(BtPairStep.way(true, false, BtPairStep.DISPLAY_PASSKEY, 42)).isEqualTo(BtPairStep.Way.MENU);
        assertWithMessage("menu shown, a PIN to type on the device: the menu's page")
                .that(BtPairStep.way(true, false, BtPairStep.DISPLAY_PIN, 1234)).isEqualTo(BtPairStep.Way.MENU);
        assertWithMessage("menu shown, out of band consent: the menu's page")
                .that(BtPairStep.way(true, false, BtPairStep.OOB_CONSENT, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.MENU);
        // a code typed on the projector: Android's prompt with its keyboard, our panel closes so it is in front
        assertWithMessage("menu shown, PIN entry: our panel closes")
                .that(BtPairStep.way(true, false, BtPairStep.PIN, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.CLOSE_PANEL);
        assertWithMessage("menu shown, passkey entry: our panel closes")
                .that(BtPairStep.way(true, false, BtPairStep.PASSKEY, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.CLOSE_PANEL);
        // another panel of ours (game menu, power menu, brightness bar) never covers Android's prompt
        assertWithMessage("other panel, consent: it closes")
                .that(BtPairStep.way(false, true, BtPairStep.CONSENT, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.CLOSE_PANEL);
        assertWithMessage("other panel, numeric comparison: it closes")
                .that(BtPairStep.way(false, true, BtPairStep.PASSKEY_CONFIRMATION, 7)).isEqualTo(BtPairStep.Way.CLOSE_PANEL);
        assertWithMessage("other panel, PIN entry: it closes")
                .that(BtPairStep.way(false, true, BtPairStep.PIN, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.CLOSE_PANEL);
        // nothing of ours on screen: Android's own prompt, untouched
        for (int v = BtPairStep.PIN; v <= BtPairStep.OOB_CONSENT; v++) {
            assertWithMessage("nothing shown, variant " + v + ": Android's prompt").that(BtPairStep.way(false, false, v, 5)).isEqualTo(BtPairStep.Way.SYSTEM);
        }
        // the base's prompt shows nothing for a code it did not get or a variant it does not know: nothing closes
        assertWithMessage("numeric comparison without a code: left as it is")
                .that(BtPairStep.way(true, false, BtPairStep.PASSKEY_CONFIRMATION, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.SYSTEM);
        assertWithMessage("display passkey without a code: left as it is")
                .that(BtPairStep.way(true, false, BtPairStep.DISPLAY_PASSKEY, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.SYSTEM);
        assertWithMessage("display PIN without a code: left as it is")
                .that(BtPairStep.way(true, true, BtPairStep.DISPLAY_PIN, BtPairStep.ERROR)).isEqualTo(BtPairStep.Way.SYSTEM);
        assertWithMessage("unknown variant: left as it is").that(BtPairStep.way(true, false, 7, 1)).isEqualTo(BtPairStep.Way.SYSTEM);
        assertWithMessage("unknown negative variant: left as it is").that(BtPairStep.way(true, true, -1, 1)).isEqualTo(BtPairStep.Way.SYSTEM);
    }

    /** What each page shows and sends (the base's prompt: TvSettings BluetoothPairingDialog.onCreate / onPair). */
    @Test void whatThePageOfEachKindShowsAndSends() {
        BtPairStep.Plan p = BtPairStep.plan(BtPairStep.PASSKEY_CONFIRMATION, 1234);
        assertWithMessage("numeric comparison: six digits").that(p.code).isEqualTo("001234");
        assertWithMessage("numeric comparison: check the code").that(p.text).isEqualTo(BtPairStep.Text.CHECK_CODE);
        assertWithMessage("numeric comparison: Pair and Cancel").that(p.pairRow).isTrue();
        assertWithMessage("numeric comparison: nothing sent on show").that(p.onShow).isEqualTo(BtPairStep.Send.NOTHING);
        assertWithMessage("numeric comparison: Pair confirms").that(p.onPair).isEqualTo(BtPairStep.Send.CONFIRM);
        p = BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR);
        assertWithMessage("consent: no code").that(p.code.isEmpty()).isTrue();
        assertWithMessage("consent: no text").that(p.text).isEqualTo(BtPairStep.Text.NONE);
        assertWithMessage("consent: Pair and Cancel").that(p.pairRow).isTrue();
        assertWithMessage("consent: Pair confirms").that(p.onPair == BtPairStep.Send.CONFIRM && p.onShow == BtPairStep.Send.NOTHING).isTrue();
        p = BtPairStep.plan(BtPairStep.OOB_CONSENT, BtPairStep.ERROR);
        assertWithMessage("oob consent: Pair sends nothing (the base marks it in progress)").that(p.onPair).isEqualTo(BtPairStep.Send.NOTHING);
        assertWithMessage("oob consent: Pair and Cancel").that(p.pairRow && p.onShow == BtPairStep.Send.NOTHING).isTrue();
        p = BtPairStep.plan(BtPairStep.DISPLAY_PASSKEY, 42);
        assertWithMessage("display passkey: six digits").that(p.code).isEqualTo("000042");
        assertWithMessage("display passkey: type it on the device").that(p.text).isEqualTo(BtPairStep.Text.TYPE_CODE);
        assertWithMessage("display passkey: Cancel only").that(p.pairRow).isFalse();
        assertWithMessage("display passkey: confirmed when shown").that(p.onShow).isEqualTo(BtPairStep.Send.CONFIRM);
        p = BtPairStep.plan(BtPairStep.DISPLAY_PIN, 7);
        assertWithMessage("display PIN: four digits").that(p.code).isEqualTo("0007");
        assertWithMessage("display PIN: the PIN sent when shown").that(p.onShow).isEqualTo(BtPairStep.Send.PIN);
        assertWithMessage("display PIN: Cancel only").that(!p.pairRow && p.text == BtPairStep.Text.TYPE_CODE).isTrue();
        assertWithMessage("a big passkey keeps its digits").that(BtPairStep.plan(BtPairStep.DISPLAY_PASSKEY, 999999).code).isEqualTo("999999");
        assertWithMessage("PIN entry: no page").that(BtPairStep.plan(BtPairStep.PIN, 1)).isNull();
        assertWithMessage("passkey entry: no page").that(BtPairStep.plan(BtPairStep.PASSKEY, 1)).isNull();
        assertWithMessage("unknown variant: no page").that(BtPairStep.plan(9, 1)).isNull();
    }

    /** Pair, Cancel, BACK, leaving the page and the stack's own end, as the base's prompt (and stock's window). */
    @Test void eachPageAnswersOnce() {
        // consent, Pair: one confirm, then leaving the page sends nothing more
        Calls c = new Calls();
        BtPairStep.Pending r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        r.shown(c);
        assertWithMessage("consent shown: nothing sent").that(c.log.isEmpty()).isTrue();
        assertWithMessage("consent Pair: the page closes").that(r.pair(c)).isTrue();
        r.left(c);
        assertWithMessage("consent Pair then the page goes: one confirm").that(c.toString()).isEqualTo("confirm");
        assertWithMessage("consent Pair: answered").that(r.answered()).isTrue();
        // consent, Cancel: the bond process is cancelled once, leaving adds nothing
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        r.cancel(c);
        r.left(c);
        r.cancel(c);
        assertWithMessage("consent Cancel: one cancel").that(c.toString()).isEqualTo("cancel");
        assertWithMessage("consent Cancel: Pair after it sends nothing").that(!r.pair(c) && "cancel".equals(c.toString())).isTrue();
        // the panel closes (HOME, auto-hide, BACK out) before an answer: cancelled, as the base's prompt on pause
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.PASSKEY_CONFIRMATION, 5));
        r.shown(c);
        r.left(c);
        assertWithMessage("comparison left unanswered: cancelled").that(c.toString()).isEqualTo("cancel");
        // numeric comparison, Pair twice (a repeated OK): one confirm
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.PASSKEY_CONFIRMATION, 5));
        r.pair(c);
        r.pair(c);
        assertWithMessage("comparison Pair twice: one confirm").that(c.toString()).isEqualTo("confirm");
        // out of band consent, Pair: nothing sent, leaving does not cancel
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.OOB_CONSENT, BtPairStep.ERROR));
        assertWithMessage("oob Pair: the page closes").that(r.pair(c)).isTrue();
        r.left(c);
        assertWithMessage("oob Pair: nothing sent, not cancelled").that(c.log.isEmpty()).isTrue();
        // display passkey: confirmed once when shown (shown again after a cover: not again), the page waits
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.DISPLAY_PASSKEY, 123));
        r.shown(c);
        r.shown(c);
        assertWithMessage("display passkey: one confirm when shown").that(c.toString()).isEqualTo("confirm");
        assertWithMessage("display passkey: Pair does not close a page without Pair").that(r.pair(c)).isFalse();
        assertWithMessage("display passkey: not answered by showing").that(r.answered()).isFalse();
        assertWithMessage("display passkey bonded: the page closes").that(r.ends("AA", BtPairStep.BONDED)).isTrue();
        r.left(c);
        assertWithMessage("display passkey bonded: not cancelled after").that(c.toString()).isEqualTo("confirm");
        // display PIN: the PIN sent once when shown; BACK cancels
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.DISPLAY_PIN, 31));
        r.shown(c);
        r.cancel(c);
        assertWithMessage("display PIN: PIN when shown, cancel on BACK").that(c.toString()).isEqualTo("pin 0031,cancel");
        // the stack ends it (bonded, or the bond dropped): the page closes, nothing sent
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        assertWithMessage("another device bonded: the page stays").that(r.ends("BB", BtPairStep.BONDED)).isFalse();
        assertWithMessage("still bonding: the page stays").that(r.ends("AA", BtPairStep.BONDING)).isFalse();
        assertWithMessage("bond dropped: the page closes").that(r.ends("AA", BtPairStep.NONE)).isTrue();
        r.left(c);
        assertWithMessage("bond dropped: nothing sent after").that(c.log.isEmpty()).isTrue();
        assertWithMessage("bond dropped: ends once").that(r.ends("AA", BtPairStep.NONE)).isFalse();
        assertWithMessage("no address: never ends").that(new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, 0)).ends(null, BtPairStep.NONE)).isFalse();
        // a new request of the same device replaces the page: the old one is not cancelled
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        assertWithMessage("same device again: replaced").that(r.replacedBy("AA")).isTrue();
        r.left(c);
        assertWithMessage("same device again: the old page cancels nothing").that(c.log.isEmpty()).isTrue();
        // a request of another device replaces it: the open one is cancelled when its page goes
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        assertWithMessage("another device: the old one stays open").that(r.replacedBy("BB")).isFalse();
        r.left(c);
        assertWithMessage("another device: the old one cancelled").that(c.toString()).isEqualTo("cancel");
        // the menu takes only what it shows
        assertWithMessage("pending knows its device").that(new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, 0)).address).isEqualTo("AA");
    }

    @Test void thePageOfEveryKindAsRecorded() {
        StringBuilder s = new StringBuilder();
        int[][] cases = {{BtPairStep.PIN, BtPairStep.ERROR}, {BtPairStep.PASSKEY, BtPairStep.ERROR},
                {BtPairStep.PASSKEY_CONFIRMATION, 7}, {BtPairStep.PASSKEY_CONFIRMATION, BtPairStep.ERROR},
                {BtPairStep.CONSENT, BtPairStep.ERROR}, {BtPairStep.DISPLAY_PASSKEY, 482913},
                {BtPairStep.DISPLAY_PASSKEY, BtPairStep.ERROR}, {BtPairStep.DISPLAY_PIN, 77},
                {BtPairStep.OOB_CONSENT, BtPairStep.ERROR}, {7, 1}};
        for (int[] k : cases) s.append(describe(k[0], k[1])).append('\n');
        MenuSnapshot.RECORDED.same("bt/bt_pair.txt", s.toString());
    }

    /** One line per request kind for the snapshot: where it goes and what its page shows and sends. */
    private static String describe(int variant, int key) {
        BtPairStep.Plan p = BtPairStep.plan(variant, key);
        String head = "variant " + variant + " key " + (key == BtPairStep.ERROR ? "-" : String.valueOf(key))
                + ": menu " + BtPairStep.way(true, false, variant, key) + ", other panel " + BtPairStep.way(false, true, variant, key)
                + ", none " + BtPairStep.way(false, false, variant, key);
        if (p == null) return head + ", no page";
        return head + ", page code '" + p.code + "' text " + p.text + " rows " + (p.pairRow ? "PAIR CANCEL" : "CANCEL")
                + " focus " + (p.pairRow ? "PAIR" : "CANCEL") + " on show " + p.onShow + " on pair " + p.onPair;
    }
}
