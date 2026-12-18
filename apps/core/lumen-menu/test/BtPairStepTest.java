// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * BtPairStep: a Bluetooth pairing request that comes while a Lumen panel is on screen (a tester, Z9X HB beta38: pairing
 * headphones from the menu's Add more devices page opened Android's Pair / Cancel prompt BEHIND the menu window). The
 * menu answers it on its own page as the stock firmware answers it in its own window, what each variant shows and sends is the
 * base's prompt (TvSettings BluetoothPairingDialog), a code to type in goes to Android's prompt with our panel closed.
 *
 * <p>The page of every variant is pinned in test/snapshots/bt/bt_pair.txt (args: the module dir, then --update to
 * rewrite it after review).
 */
public final class BtPairStepTest {
    private static int passed, failed;

    private static void ok(String what, boolean cond) {
        if (cond) passed++;
        else { failed++; System.out.println("FAIL " + what); }
    }

    /** What the stack was told, in order (the menu's BluetoothDevice calls). */
    static final class Calls implements BtPairStep.Bond {
        final List<String> log = new ArrayList<>();
        @Override public void confirm() { log.add("confirm"); }
        @Override public void pin(String code) { log.add("pin " + code); }
        @Override public void cancel() { log.add("cancel"); }
        @Override public String toString() { return String.join(",", log); }
    }

    public static void main(String[] a) throws IOException {
        ways();
        plans();
        flows();
        snapshot(a.length > 0 ? Paths.get(a[0]) : null, a.length > 1 && "--update".equals(a[1]));
        System.out.println("BtPairStepTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    /** Where a request goes: never behind a panel of ours. */
    private static void ways() {
        // the bug: the menu on screen, headphones ask for consent: the menu's page, the broadcast stops there
        ok("menu shown, consent: the menu's page", BtPairStep.way(true, false, BtPairStep.CONSENT, BtPairStep.ERROR)
                == BtPairStep.Way.MENU);
        ok("menu shown, numeric comparison: the menu's page",
                BtPairStep.way(true, false, BtPairStep.PASSKEY_CONFIRMATION, 123456) == BtPairStep.Way.MENU);
        ok("menu shown, a passkey to type on a keyboard: the menu's page",
                BtPairStep.way(true, false, BtPairStep.DISPLAY_PASSKEY, 42) == BtPairStep.Way.MENU);
        ok("menu shown, a PIN to type on the device: the menu's page",
                BtPairStep.way(true, false, BtPairStep.DISPLAY_PIN, 1234) == BtPairStep.Way.MENU);
        ok("menu shown, out of band consent: the menu's page",
                BtPairStep.way(true, false, BtPairStep.OOB_CONSENT, BtPairStep.ERROR) == BtPairStep.Way.MENU);
        // a code typed on the projector: Android's prompt with its keyboard, our panel closes so it is in front
        ok("menu shown, PIN entry: our panel closes", BtPairStep.way(true, false, BtPairStep.PIN, BtPairStep.ERROR)
                == BtPairStep.Way.CLOSE_PANEL);
        ok("menu shown, passkey entry: our panel closes",
                BtPairStep.way(true, false, BtPairStep.PASSKEY, BtPairStep.ERROR) == BtPairStep.Way.CLOSE_PANEL);
        // another panel of ours (game menu, power menu, brightness bar) never covers Android's prompt
        ok("other panel, consent: it closes", BtPairStep.way(false, true, BtPairStep.CONSENT, BtPairStep.ERROR)
                == BtPairStep.Way.CLOSE_PANEL);
        ok("other panel, numeric comparison: it closes",
                BtPairStep.way(false, true, BtPairStep.PASSKEY_CONFIRMATION, 7) == BtPairStep.Way.CLOSE_PANEL);
        ok("other panel, PIN entry: it closes", BtPairStep.way(false, true, BtPairStep.PIN, BtPairStep.ERROR)
                == BtPairStep.Way.CLOSE_PANEL);
        // nothing of ours on screen: Android's own prompt, untouched
        for (int v = BtPairStep.PIN; v <= BtPairStep.OOB_CONSENT; v++) {
            ok("nothing shown, variant " + v + ": Android's prompt", BtPairStep.way(false, false, v, 5) == BtPairStep.Way.SYSTEM);
        }
        // the base's prompt shows nothing for a code it did not get or a variant it does not know: nothing closes
        ok("numeric comparison without a code: left as it is",
                BtPairStep.way(true, false, BtPairStep.PASSKEY_CONFIRMATION, BtPairStep.ERROR) == BtPairStep.Way.SYSTEM);
        ok("display passkey without a code: left as it is",
                BtPairStep.way(true, false, BtPairStep.DISPLAY_PASSKEY, BtPairStep.ERROR) == BtPairStep.Way.SYSTEM);
        ok("display PIN without a code: left as it is",
                BtPairStep.way(true, true, BtPairStep.DISPLAY_PIN, BtPairStep.ERROR) == BtPairStep.Way.SYSTEM);
        ok("unknown variant: left as it is", BtPairStep.way(true, false, 7, 1) == BtPairStep.Way.SYSTEM);
        ok("unknown negative variant: left as it is", BtPairStep.way(true, true, -1, 1) == BtPairStep.Way.SYSTEM);
    }

    /** What each page shows and sends (the base's prompt: TvSettings BluetoothPairingDialog.onCreate / onPair). */
    private static void plans() {
        BtPairStep.Plan p = BtPairStep.plan(BtPairStep.PASSKEY_CONFIRMATION, 1234);
        ok("numeric comparison: six digits", "001234".equals(p.code));
        ok("numeric comparison: check the code", p.text == BtPairStep.Text.CHECK_CODE);
        ok("numeric comparison: Pair and Cancel", p.pairRow);
        ok("numeric comparison: nothing sent on show", p.onShow == BtPairStep.Send.NOTHING);
        ok("numeric comparison: Pair confirms", p.onPair == BtPairStep.Send.CONFIRM);
        p = BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR);
        ok("consent: no code", p.code.isEmpty());
        ok("consent: no text", p.text == BtPairStep.Text.NONE);
        ok("consent: Pair and Cancel", p.pairRow);
        ok("consent: Pair confirms", p.onPair == BtPairStep.Send.CONFIRM && p.onShow == BtPairStep.Send.NOTHING);
        p = BtPairStep.plan(BtPairStep.OOB_CONSENT, BtPairStep.ERROR);
        ok("oob consent: Pair sends nothing (the base marks it in progress)", p.onPair == BtPairStep.Send.NOTHING);
        ok("oob consent: Pair and Cancel", p.pairRow && p.onShow == BtPairStep.Send.NOTHING);
        p = BtPairStep.plan(BtPairStep.DISPLAY_PASSKEY, 42);
        ok("display passkey: six digits", "000042".equals(p.code));
        ok("display passkey: type it on the device", p.text == BtPairStep.Text.TYPE_CODE);
        ok("display passkey: Cancel only", !p.pairRow);
        ok("display passkey: confirmed when shown", p.onShow == BtPairStep.Send.CONFIRM);
        p = BtPairStep.plan(BtPairStep.DISPLAY_PIN, 7);
        ok("display PIN: four digits", "0007".equals(p.code));
        ok("display PIN: the PIN sent when shown", p.onShow == BtPairStep.Send.PIN);
        ok("display PIN: Cancel only", !p.pairRow && p.text == BtPairStep.Text.TYPE_CODE);
        ok("a big passkey keeps its digits", "999999".equals(BtPairStep.plan(BtPairStep.DISPLAY_PASSKEY, 999999).code));
        ok("PIN entry: no page", BtPairStep.plan(BtPairStep.PIN, 1) == null);
        ok("passkey entry: no page", BtPairStep.plan(BtPairStep.PASSKEY, 1) == null);
        ok("unknown variant: no page", BtPairStep.plan(9, 1) == null);
    }

    /** Pair, Cancel, BACK, leaving the page and the stack's own end, as the base's prompt (and stock's window). */
    private static void flows() {
        // consent, Pair: one confirm, then leaving the page sends nothing more
        Calls c = new Calls();
        BtPairStep.Pending r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        r.shown(c);
        ok("consent shown: nothing sent", c.log.isEmpty());
        ok("consent Pair: the page closes", r.pair(c));
        r.left(c);
        ok("consent Pair then the page goes: one confirm", "confirm".equals(c.toString()));
        ok("consent Pair: answered", r.answered());
        // consent, Cancel: the bond process is cancelled once, leaving adds nothing
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        r.cancel(c);
        r.left(c);
        r.cancel(c);
        ok("consent Cancel: one cancel", "cancel".equals(c.toString()));
        ok("consent Cancel: Pair after it sends nothing", !r.pair(c) && "cancel".equals(c.toString()));
        // the panel closes (HOME, auto-hide, BACK out) before an answer: cancelled, as the base's prompt on pause
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.PASSKEY_CONFIRMATION, 5));
        r.shown(c);
        r.left(c);
        ok("comparison left unanswered: cancelled", "cancel".equals(c.toString()));
        // numeric comparison, Pair twice (a repeated OK): one confirm
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.PASSKEY_CONFIRMATION, 5));
        r.pair(c);
        r.pair(c);
        ok("comparison Pair twice: one confirm", "confirm".equals(c.toString()));
        // out of band consent, Pair: nothing sent, leaving does not cancel
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.OOB_CONSENT, BtPairStep.ERROR));
        ok("oob Pair: the page closes", r.pair(c));
        r.left(c);
        ok("oob Pair: nothing sent, not cancelled", c.log.isEmpty());
        // display passkey: confirmed once when shown (shown again after a cover: not again), the page waits
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.DISPLAY_PASSKEY, 123));
        r.shown(c);
        r.shown(c);
        ok("display passkey: one confirm when shown", "confirm".equals(c.toString()));
        ok("display passkey: Pair does not close a page without Pair", !r.pair(c));
        ok("display passkey: not answered by showing", !r.answered());
        ok("display passkey bonded: the page closes", r.ends("AA", BtPairStep.BONDED));
        r.left(c);
        ok("display passkey bonded: not cancelled after", "confirm".equals(c.toString()));
        // display PIN: the PIN sent once when shown; BACK cancels
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.DISPLAY_PIN, 31));
        r.shown(c);
        r.cancel(c);
        ok("display PIN: PIN when shown, cancel on BACK", "pin 0031,cancel".equals(c.toString()));
        // the stack ends it (bonded, or the bond dropped): the page closes, nothing sent
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        ok("another device bonded: the page stays", !r.ends("BB", BtPairStep.BONDED));
        ok("still bonding: the page stays", !r.ends("AA", BtPairStep.BONDING));
        ok("bond dropped: the page closes", r.ends("AA", BtPairStep.NONE));
        r.left(c);
        ok("bond dropped: nothing sent after", c.log.isEmpty());
        ok("bond dropped: ends once", !r.ends("AA", BtPairStep.NONE));
        ok("no address: never ends", !new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, 0)).ends(null, BtPairStep.NONE));
        // a new request of the same device replaces the page: the old one is not cancelled
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        ok("same device again: replaced", r.replacedBy("AA"));
        r.left(c);
        ok("same device again: the old page cancels nothing", c.log.isEmpty());
        // a request of another device replaces it: the open one is cancelled when its page goes
        c = new Calls();
        r = new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, BtPairStep.ERROR));
        ok("another device: the old one stays open", !r.replacedBy("BB"));
        r.left(c);
        ok("another device: the old one cancelled", "cancel".equals(c.toString()));
        // the menu takes only what it shows
        ok("pending knows its device", "AA".equals(new BtPairStep.Pending("AA", BtPairStep.plan(BtPairStep.CONSENT, 0)).address));
    }

    /** The page of every variant, one line each, against test/snapshots/bt/bt_pair.txt. */
    private static void snapshot(Path module, boolean update) throws IOException {
        StringBuilder s = new StringBuilder();
        int[][] cases = {{BtPairStep.PIN, BtPairStep.ERROR}, {BtPairStep.PASSKEY, BtPairStep.ERROR},
                {BtPairStep.PASSKEY_CONFIRMATION, 7}, {BtPairStep.PASSKEY_CONFIRMATION, BtPairStep.ERROR},
                {BtPairStep.CONSENT, BtPairStep.ERROR}, {BtPairStep.DISPLAY_PASSKEY, 482913},
                {BtPairStep.DISPLAY_PASSKEY, BtPairStep.ERROR}, {BtPairStep.DISPLAY_PIN, 77},
                {BtPairStep.OOB_CONSENT, BtPairStep.ERROR}, {7, 1}};
        for (int[] k : cases) s.append(BtPairStep.describe(k[0], k[1])).append('\n');
        if (module == null) return;
        Path exp = module.resolve("test/snapshots/bt/bt_pair.txt");
        if (update) {
            Files.createDirectories(exp.getParent());
            Files.write(exp, s.toString().getBytes(StandardCharsets.UTF_8));
            System.out.println("updated " + exp);
            return;
        }
        String want = Files.exists(exp) ? new String(Files.readAllBytes(exp), StandardCharsets.UTF_8) : "";
        ok("pairing pages equal test/snapshots/bt/bt_pair.txt", want.equals(s.toString()));
        if (!want.equals(s.toString())) System.out.println("--- want\n" + want + "--- got\n" + s);
    }
}
