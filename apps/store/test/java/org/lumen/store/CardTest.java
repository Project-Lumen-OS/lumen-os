// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Card: the state and the versions of one entry, by what is offered and what runs, and the buttons of its page. */
public final class CardTest {
    static final Map<String, Card.Op> NONE = Collections.emptyMap();

    static Access.Offer offer(String id, Access.State st, boolean removable) throws Exception {
        String json = CatalogTest.catalog(CatalogTest.module("", CatalogTest.build(""))
                .replace("\"dynamic-light\"", "\"" + id + "\"").replace("org.lumen.module.dynamiclight", "org.lumen.module." + id));
        Catalog.Module m = Catalog.parse(json, CatalogTest.KEY).modules.get(0);
        Catalog.Build b = st == Access.State.INSTALL || st == Access.State.UPDATE ? m.builds.get(0) : null;
        return new Access.Offer(m, st, b, removable);
    }

    static List<Actions.Action> buttons(Card c) { return Actions.of(c, Actions.Facts.NONE); }

    /** An installed module can be switched off and on again; off, nothing of it is opened or pinned. */
    @Test
    public void aModuleIsSwitchedOffAndOnAgain() throws Exception {
        Catalog.Module m = CatalogTest.ok(CatalogTest.catalog(CatalogTest.module("", CatalogTest.build("")))).modules.get(0);
        Actions.Facts all = new Actions.Facts(true, true, true);
        Card on = new Card(Access.decide(m, StoreAppsTest.U64, new Access.Installed(true, 3, Set.of(CatalogTest.KEY), false), CatalogTest.KEY), "1.0.2", null);
        assertThat(on.state).isEqualTo(Card.State.INSTALLED);
        assertThat(Actions.of(on, all)).containsExactly(Actions.Action.OPEN, Actions.Action.PIN_QUICK, Actions.Action.PIN_KEY, Actions.Action.DISABLE, Actions.Action.REMOVE).inOrder();
        Card off = new Card(Access.decide(m, StoreAppsTest.U64, new Access.Installed(true, 3, Set.of(CatalogTest.KEY), false, false), CatalogTest.KEY), "1.0.2", null);
        assertThat(off.state).isEqualTo(Card.State.OFF);
        assertThat(Actions.of(off, all)).containsExactly(Actions.Action.ENABLE, Actions.Action.REMOVE).inOrder();
        Card refused = new Card(off.offer, "1.0.2", Card.Op.notSwitched());
        assertThat(refused.state).isEqualTo(Card.State.FAILED);
        assertThat(refused.why).isEqualTo(Card.Why.SWITCH);
        assertThat(Steps.now(refused)).isNull();
        Access.Offer update = offer("dd", Access.State.UPDATE, true);
        for (Card.Why why : Card.Why.values()) {                       // "try again" stands only on the button that does what has failed
            boolean install = why == Card.Why.DOWNLOAD || why == Card.Why.STICK || why == Card.Why.SPACE || why == Card.Why.CHECK || why == Card.Why.INSTALL;
            assertThat(Actions.again(new Card(update, "0.9", Card.Op.failed(why)))).isEqualTo(install);
        }
        assertThat(Actions.again(on)).isFalse();
        Card ofTheImage = new Card(Access.decide(m, StoreAppsTest.U64, new Access.Installed(true, 3, Set.of(CatalogTest.KEY), true), CatalogTest.KEY), "1.0.2", null);
        assertThat(buttons(ofTheImage)).containsExactly(Actions.Action.DISABLE);      // it cannot be removed, and it can be switched off
    }

    @Test
    public void namesTheVersionOfItsState() throws Exception {
        Card installed = new Card(offer("bb", Access.State.INSTALLED, true), "2.0", null);
        assertThat(installed.state).isEqualTo(Card.State.INSTALLED);
        assertThat(installed.version).isEqualTo("2.0");
        Card update = new Card(offer("dd", Access.State.UPDATE, true), "0.9", null);
        assertThat(update.state).isEqualTo(Card.State.UPDATE);
        assertThat(update.version).isEqualTo("1.0.2");
        assertThat(update.have).isEqualTo("0.9");
        Card refused = new Card(offer("ee", Access.State.REFUSED, false), "7", null);
        assertThat(refused.state).isEqualTo(Card.State.REFUSED);
        assertThat(refused.version).isEqualTo("");
        Card available = new Card(offer("aa", Access.State.INSTALL, false), "", null);
        assertThat(available.state).isEqualTo(Card.State.AVAILABLE);
        assertThat(available.version).isEqualTo("1.0.2");
    }

    @Test
    public void theShelfLeavesOutWhatTheUnitMayNotSee() throws Exception {
        List<Access.Offer> offers = List.of(offer("bb", Access.State.INSTALLED, true), offer("cc", Access.State.HIDDEN, false));
        Shelf s = Shelf.of(offers, Map.of("org.lumen.module.bb", "2.0"), NONE);
        assertThat(s.cards).hasSize(1);
        assertThat(s.cards.get(0).module().id).isEqualTo("bb");
        assertThat(s.cards.get(0).version).isEqualTo("2.0");
        assertThat(Shelf.of(offers.subList(1, 2), Collections.emptyMap(), NONE).cards).isEmpty();
    }

    @Test
    public void aRunningOperationReplacesTheOffer() throws Exception {
        Card aa = new Card(offer("aa", Access.State.INSTALL, false), "", Card.Op.downloading(140));
        assertThat(aa.state).isEqualTo(Card.State.DOWNLOADING);
        assertThat(aa.percent).isEqualTo(100);
        assertThat(aa.version).isEqualTo("1.0.2");
        assertThat(buttons(aa)).containsExactly(Actions.Action.BACK, Actions.Action.CANCEL).inOrder();      // Back has the focus
        Card bb = new Card(offer("bb", Access.State.UPDATE, true), "", Card.Op.installing());
        assertThat(bb.state).isEqualTo(Card.State.INSTALLING);
        assertThat(buttons(bb)).containsExactly(Actions.Action.BACK);
        Card dd = new Card(offer("dd", Access.State.INSTALLED, true), "0.9", Card.Op.removing());
        assertThat(dd.state).isEqualTo(Card.State.REMOVING);
        assertThat(dd.version).isEqualTo("0.9");
        assertThat(buttons(dd)).containsExactly(Actions.Action.BACK);
        Card ee = new Card(offer("ee", Access.State.INSTALL, false), "", Card.Op.failed(Card.Why.DOWNLOAD));
        assertThat(ee.state).isEqualTo(Card.State.FAILED);
        assertThat(buttons(ee)).containsExactly(Actions.Action.INSTALL);
        assertThat(Card.Op.downloading(-3).percent).isEqualTo(0);
        for (Card.State st : Card.State.values()) {
            boolean running = st == Card.State.DOWNLOADING || st == Card.State.INSTALLING || st == Card.State.REMOVING;
            assertThat(st.running()).isEqualTo(running);
        }
    }

    /** An update Android refused: the card still names what is installed and what is offered, the button is back. */
    @Test
    public void aFailedUpdateNamesTheInstalledVersion() throws Exception {
        List<Access.Offer> offers = List.of(offer("aa", Access.State.UPDATE, true), offer("bb", Access.State.INSTALLED, true));
        Shelf s = Shelf.of(offers, Map.of("org.lumen.module.aa", "0.9", "org.lumen.module.bb", "2.0"),
                Map.of("org.lumen.module.aa", Card.Op.failed(Card.Why.INSTALL)));
        Card failed = s.cards.get(0), other = s.cards.get(1);
        assertThat(failed.state).isEqualTo(Card.State.FAILED);
        assertThat(failed.why).isEqualTo(Card.Why.INSTALL);
        assertThat(failed.have).isEqualTo("0.9");
        assertThat(failed.version).isEqualTo("1.0.2");
        assertThat(buttons(failed)).containsExactly(Actions.Action.UPDATE, Actions.Action.REMOVE).inOrder();
        assertThat(other.state).isEqualTo(Card.State.INSTALLED);        // another module's failure is not its own
        assertThat(other.why).isEqualTo(Card.Why.NONE);
        assertThat(other.version).isEqualTo("2.0");
    }

    @Test
    public void whatTheImageCarriesIsBuiltIn() throws Exception {
        Access.Unit unit = new Access.Unit("aa1", 150, 1);
        Access.Installed inImage = new Access.Installed(true, 19, AccessTest.set(CatalogTest.KEY), true);
        Catalog.Module app = Catalog.parse(CatalogTest.catalog(CatalogTest.AIRPLAY), CatalogTest.KEY).modules.get(0);
        Card airplay = new Card(Access.decide(app, unit, inImage, CatalogTest.KEY), "1", null);
        assertThat(airplay.offer.kept).isEqualTo(Access.Kept.BUILT_IN);
        assertThat(airplay.state).isEqualTo(Card.State.BUILT_IN);
        assertThat(buttons(airplay)).containsExactly(Actions.Action.BACK);
        Catalog.Module carried = Catalog.parse(CatalogTest.catalog(AccessTest.CARRIED), CatalogTest.KEY).modules.get(0);
        Card addOn = new Card(Access.decide(carried, unit, inImage, CatalogTest.KEY), "1", null);
        assertThat(addOn.offer.kept).isEqualTo(Access.Kept.NONE);
        assertThat(addOn.state).isEqualTo(Card.State.INSTALLED);
        assertThat(buttons(addOn)).containsExactly(Actions.Action.BACK);
    }

    @Test
    public void buttonsByOffer() throws Exception {
        assertThat(buttons(new Card(offer("aa", Access.State.INSTALL, false), "", null))).containsExactly(Actions.Action.INSTALL);
        assertThat(buttons(new Card(offer("bb", Access.State.UPDATE, true), "1", null)))
                .containsExactly(Actions.Action.UPDATE, Actions.Action.REMOVE).inOrder();
        assertThat(buttons(new Card(offer("cc", Access.State.INSTALLED, true), "1", null))).containsExactly(Actions.Action.REMOVE);
        assertThat(buttons(new Card(offer("dd", Access.State.INSTALLED, false), "1", null))).containsExactly(Actions.Action.BACK);
        assertThat(buttons(new Card(offer("ee", Access.State.REFUSED, true), "1", null))).containsExactly(Actions.Action.BACK);    // never removed
        assertThat(buttons(new Card(offer("ff", Access.State.UPDATE, false), "1", null))).containsExactly(Actions.Action.UPDATE);
    }
}
