// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.panel.GmpfFeatures;
import org.lumen.projector.panel.HidlRows;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.projector.panel.ProjectorMenu;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The serial port of the T10: its page, what the port hears of the menu, and what a command at the port changes. The numbers of the calls are those of the Z9X (OwnCalls). */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlSerialTest extends MenuSession {
    private static final String LISTENS = "428", REPORT = "g2 113";
    private static final int CONSOLE = 29;
    private GmpfFeatures menu;

    public HidlSerialTest() { super(new HidlFamily()); }

    private void on(String model, boolean port) throws Exception {
        FakeHwBinder.system = null;
        for (String kept : new String[] {"sMenu", "sStore"}) ReflectionHelpers.setStaticField(ProjectorMenu.class, kept, null);
        MenuOnScreen.install(app, Model.of(model).json);
        start(model);
        fresh(() -> {
            family.keepsAll();
            for (String flag : new String[] {"g2 124", "g2 130", "g2 132"}) Vendor.ANSWERS.put(flag, 0);
            Vendor.ANSWERS.put("g2 122", port ? 1 : 0);
        });
        menu = HidlRows.menu(app);
        settled();
        order();
    }

    private MenuState read() {
        MenuState[] now = new MenuState[1];
        menu.read(s -> now[0] = s);
        settled();
        return now[0];
    }

    private Result choose(FeatureId f, String v) {
        Result[] r = new Result[1];
        menu.set(f, v, x -> r[0] = x);
        settled();
        return r[0];
    }

    /** The calls of the app with these numbers since the last look. */
    private List<String> sent(String... numbers) {
        return order().stream().filter(c -> List.of(numbers).contains(c.substring(0, c.indexOf('(')))).collect(Collectors.toList());
    }

    @Test public void thePageShowsAndWritesWhatTheVendorKeeps() throws Exception {
        on("g0070", false);
        MenuState now = read();
        assertThat(now.get(FeatureId.SERIAL_SWITCH)).isEqualTo("off");
        assertThat(now.get(FeatureId.SERIAL_ID_GROUP)).isEqualTo("c");
        assertThat(now.get(FeatureId.SERIAL_ID_NUMBER)).isEqualTo("7");
        FeatureId[] flags = {FeatureId.SERIAL_MASTER, FeatureId.SERIAL_ACK_ALL, FeatureId.SERIAL_ACK_GROUP};
        String[] calls = {"g2 125", "g2 131", "g2 133"};
        for (int i = 0; i < flags.length; i++) {
            order();
            Result r = choose(flags[i], "on");
            assertWithMessage("%s", flags[i]).that(r.kind).isEqualTo(ResultKind.DONE);
            assertThat(r.after.on(flags[i])).isTrue();
            assertThat(sent("g2 125", "g2 131", "g2 133")).containsExactly(calls[i] + "(1)");
        }
        assertThat(choose(FeatureId.SERIAL_ID_GROUP, "z").after.get(FeatureId.SERIAL_ID_GROUP)).isEqualTo("z");
        assertThat(choose(FeatureId.SERIAL_ID_NUMBER, "20").after.get(FeatureId.SERIAL_ID_NUMBER)).isEqualTo("20");
        assertThat(sent("g2 135")).containsExactly("g2 135(Z, 7)", "g2 135(Z, 20)").inOrder();
        assertThat(choose(FeatureId.SERIAL_ID_NUMBER, "21").kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent("g2 135")).isEmpty();
    }

    /** Without a listener the vendor drops the commands that the settings app of the stock carries out. */
    @Test public void aPortThatGoesOnIsHeardAtOnceAndAfterEachStart() throws Exception {
        on("g0070", false);
        assertThat(FakeHwBinder.system).isNull();
        assertThat(choose(FeatureId.SERIAL_SWITCH, "on").kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(LISTENS)).hasSize(1);
        assertThat(FakeHwBinder.system).isNotNull();
        choose(FeatureId.SERIAL_SWITCH, "off");
        assertThat(sent(LISTENS)).isEmpty();
        Vendor.ANSWERS.put("g2 122", 1);
        Family.start(app);
        HalController.get(app).runLateConnectHooks();                // as every start of the app does behind its parts
        settled();
        assertThat(sent(LISTENS)).isNotEmpty();
    }

    @Test public void aChangeInTheMenuIsToldToThePort() throws Exception {
        on("g0070", true);
        choose(FeatureId.LAMP, "7");
        choose(FeatureId.SOUND_MODE, "music");
        assertThat(sent(REPORT)).containsExactly(REPORT + "(5, 7)", REPORT + "(4, 2)").inOrder();
        choose(FeatureId.SERIAL_ACK_ALL, "on");
        assertWithMessage("the page itself is no news").that(sent(REPORT)).isEmpty();
        Vendor.refuse("176(3)");
        choose(FeatureId.LAMP, "3");
        assertWithMessage("nothing changed").that(sent(REPORT)).isEmpty();
    }

    @Test public void aCommandAtThePortGoesThroughTheMenu() throws Exception {
        on("g0070", true);
        choose(FeatureId.SERIAL_SWITCH, "on");
        order();
        FakeHwBinder.systemEvent(CONSOLE, "05:4");
        settled();
        run(3_000);
        settled();
        assertThat(sent("176")).containsExactly("176(4)");
        FakeHwBinder.systemEvent(7, "05:9");
        FakeHwBinder.systemEvent(CONSOLE, "05:");
        settled();
        assertThat(sent("176")).isEmpty();
    }

    @Test public void aProjectorWithoutThePortHearsNothingOfIt() throws Exception {
        on("g0082", true);
        read();
        choose(FeatureId.LAMP, "7");
        assertThat(sent("g2 122", REPORT, LISTENS)).isEmpty();
        assertThat(FakeHwBinder.system).isNull();
    }
}
