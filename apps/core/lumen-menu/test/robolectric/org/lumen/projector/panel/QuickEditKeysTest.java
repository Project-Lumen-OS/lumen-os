// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.projector.panel.MenuOnScreen.BACK;
import static org.lumen.projector.panel.MenuOnScreen.DOWN;
import static org.lumen.projector.panel.MenuOnScreen.LEFT;
import static org.lumen.projector.panel.MenuOnScreen.OK;
import static org.lumen.projector.panel.MenuOnScreen.RIGHT;
import static org.lumen.projector.panel.MenuOnScreen.UP;

import android.app.Application;
import android.content.Context;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Model;
import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.Presentation;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.menu.quick.QuickLayoutJson;
import org.lumen.menu.quick.QuickPacker;
import org.lumen.projector.R;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/**
 * The card of an X50 Ultra, which is full from the first day, with nothing but the keys of its remote: each task with every press that it takes, so
 * a longer way is seen. Its lines: auto correction, keystone, zoom; picture, sound, focus; input, Bluetooth, 3D; game, projection, eye.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class QuickEditKeysTest {
    private static final String STORED = "lumen_quick_menu", MODULE = "a.module/speed";

    private final Model x50 = Model.of("g0111");
    private final TestProjector device = new TestProjector();
    private Application app;
    private MenuOnScreen screen;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        MenuOnScreen.install(app, x50.json);
        FakePorts.install(app);
        ReflectionHelpers.setStaticField(InputTiles.class, "known", List.of());
        ReflectionHelpers.setStaticField(AppTiles.class, "known", Map.of());
        device.implemented.addAll(EnumSet.allOf(FeatureId.class));
        for (FeatureId f : x50.menu.features()) {
            List<String> options = x50.menu.options(f);
            if (!options.isEmpty()) device.holds.put(f, options.get(0));
            else if (f.kind == FeatureKind.TOGGLE) device.holds.put(f, "off");
        }
        start().show(null);
    }

    private MenuOnScreen start() { return screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread())); }

    @After
    public void close() {
        AddOnRows.install(null);
        screen.close();
    }

    /** What was read elsewhere has arrived. */
    private static void read() throws Exception {
        ReflectionHelpers.<ExecutorService>getStaticField(InputTiles.class, "BG").submit(() -> { }).get();
        ReflectionHelpers.<ExecutorService>getStaticField(AppTiles.class, "BG").submit(() -> { }).get();
        MenuOnScreen.idle(500);
    }

    private void press(int... keys) {
        for (int k : keys) {
            screen.press(k);
            MenuOnScreen.idle(400);
        }
    }

    /** OK for 600 ms. */
    private void hold() { hold(5); }

    private void hold(int repeats) {
        screen.hold(OK, repeats);
        MenuOnScreen.idle(400);
    }

    private boolean editing() { return !MenuOnScreen.all(screen.root(), QuickEditSheet.class).isEmpty(); }

    /** The line of the sheet with the focus, null while it is on the card. */
    private String line() { return MenuOnScreen.all(screen.root(), QuickEditSheet.class).get(0).focused(); }

    private String tile() { return MenuOnScreen.all(screen.root(), QuickCardView.class).get(0).focusedKey(); }

    private String raw() { return Settings.Secure.getString(app.getContentResolver(), STORED); }

    private QuickLayout stored() { return QuickLayoutJson.parse(raw()); }

    private List<String> card() {
        List<String> out = new ArrayList<>();
        for (CardTile t : MenuOnScreen.all(screen.root(), CardTile.class)) out.add(t.key);
        return out;
    }

    @Test
    public void onlyTheGearAndThePencilAreRound() {
        List<String> round = new ArrayList<>();
        for (CardTile t : MenuOnScreen.all(screen.root(), CardTile.class)) if (t.kind == CardTile.Kind.ROUND) round.add(t.key);
        assertThat(round).containsExactly("edit", "general").inOrder();
        assertThat(card()).containsNoneOf("network", "theme");
    }

    /** Nine presses for an input in the place of the 3D tile, which is one press from coming back. */
    @Test
    public void anInputTakesThePlaceOfATileOfTheFullCard() throws Exception {
        press(UP, OK);
        read();
        assertThat(line()).isEqualTo("often.network");
        press(DOWN, DOWN, DOWN);
        assertThat(line()).isEqualTo("often.input:2");
        List<String> before = card();
        press(OK);
        assertThat(tile()).isEqualTo("eye");
        assertWithMessage("nothing has changed yet").that(card()).isEqualTo(before);
        press(UP);
        assertThat(tile()).isEqualTo("picture.3d");
        press(OK);
        assertThat(line()).isEqualTo("often.input:3");
        press(BACK);
        assertThat(editing()).isFalse();
        QuickLayout d = stored();
        assertThat(d.has("picture.3d")).isFalse();
        assertThat(d.get("input:2").as).isEqualTo(Presentation.SMALL);
        assertThat(d.indexOf("input:2")).isEqualTo(d.indexOf("bluetooth") + 1);
        assertThat(screen.tile("input:2").title().toString()).isEqualTo("HDMI 2");
        press(UP, OK);
        assertThat(line()).isEqualTo("often.network");
    }

    @Test
    public void backLeavesAFullCardAsItIs() {
        press(UP, OK, DOWN);
        assertThat(line()).isEqualTo("often.theme");
        List<String> before = card();
        press(OK, LEFT, UP, BACK);
        assertThat(card()).isEqualTo(before);
        assertThat(line()).isEqualTo("often.theme");
        press(BACK);
        assertThat(editing()).isFalse();
        assertThat(tile()).isEqualTo("edit");
        assertThat(raw()).isNull();
    }

    /** The arrows pass by what always stays: from the first line there is no way up to the buttons. */
    @Test
    public void theGearAndThePencilCannotGo() {
        press(UP, OK, OK);
        for (int i = 0; i < 6; i++) press(UP);
        assertThat(tile()).isAnyOf("keystone.ak_now", "keystone", "zoom");
        press(BACK, BACK);
        assertThat(raw()).isNull();
    }

    // ------------------------------------------------------------------ a held OK
    @Test
    public void aHeldOkTakesATileAwayInFourPresses() {
        press(DOWN, DOWN, DOWN, RIGHT);
        assertThat(tile()).isEqualTo("projection");
        hold();
        assertThat(line()).isEqualTo("move");
        press(DOWN, OK);
        assertThat(line()).isEqualTo("often.projection");
        press(BACK);
        assertThat(editing()).isFalse();
        assertThat(stored().has("projection")).isFalse();
        assertWithMessage("the one that has come into its place").that(tile()).isEqualTo("eye");
    }

    @Test
    public void aHeldOkMovesATile() {
        press(DOWN, DOWN, DOWN, RIGHT);
        hold();
        press(OK, UP, OK, BACK);
        assertThat(editing()).isFalse();
        assertThat(QuickPacker.pack(stored()).lineOf("projection")).isEqualTo(2);
        assertThat(tile()).isEqualTo("projection");
    }

    @Test
    public void aHeldOkAndBackChangeNothing() {
        press(DOWN, DOWN, DOWN, RIGHT);
        hold();
        press(BACK);
        assertThat(editing()).isFalse();
        assertThat(tile()).isEqualTo("projection");
        assertThat(raw()).isNull();
    }

    /** The key repeats already, but nobody has held it for long: the page of the tile opens as with any OK. */
    @Test
    public void aSlowOkIsAnOk() {
        press(DOWN, DOWN, DOWN, RIGHT);
        hold(4);
        assertThat(editing()).isFalse();
        assertThat(screen.panel().depth()).isEqualTo(2);
    }

    /** What a held OK did before it does now, from the first repeat on: eye protection has its modes there, a choice its options, and the gear and the pencil know no other OK. */
    @Test
    public void aHeldOkThatWasTakenStaysAsItWas() {
        press(DOWN, DOWN, DOWN, RIGHT, RIGHT);
        assertThat(tile()).isEqualTo("eye");
        hold(1);
        assertThat(editing()).isFalse();
        assertThat(screen.panel().depth()).isEqualTo(2);
        assertThat(screen.lines()).isNotEmpty();
        press(BACK, UP, UP, UP, UP);
        assertThat(tile()).isEqualTo("general");
        hold();
        assertThat(screen.panel().isAllMode()).isTrue();
        screen.menu.dismiss();
        MenuOnScreen.idle(1_000);
        Settings.Secure.putString(app.getContentResolver(), STORED, "{\"v\": 1, \"density\": \"tiles\", \"items\": [{\"id\": \"picture.memc\", \"as\": \"wide\"}], \"seen\": []}");
        screen.show(null);
        assertThat(screen.tile("picture.memc").requestFocus()).isTrue();
        hold(1);
        assertThat(editing()).isFalse();
        assertThat(screen.rows()).containsExactly("picture.memc");
    }

    // ------------------------------------------------------------------ the way through the list
    /** The key away from the card, whichever side the menu is on. */
    @Test
    public void oneKeyGoesFromGroupToGroup() {
        for (String side : new String[] {"left", "right"}) {
            screen.close();
            assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_SIDE, side)).isTrue();
            start().show(null);
            int on = side.equals("left") ? RIGHT : LEFT, back = side.equals("left") ? LEFT : RIGHT;
            press(UP, OK);
            String first = line();
            List<String> lines = new ArrayList<>();
            for (int i = 0; i < 20 && !"reset".equals(line()); i++) {
                lines.add(line());
                press(on);
            }
            assertWithMessage(side + ": a line of each group, then Reset " + lines).that(line()).isEqualTo("reset");
            assertWithMessage(side).that(lines.size()).isAtLeast(x50.spec.allSettings.size());
            assertWithMessage(side).that(lines).containsNoDuplicates();
            press(on);
            assertWithMessage(side + ": and from the top again").that(line()).isEqualTo(first);
            press(on, back);
            assertWithMessage(side + ": on the card").that(line()).isNull();
            for (int i = 0; i < 3 && line() == null; i++) press(on);
            assertWithMessage(side + ": back on the same line").that(line()).isEqualTo(lines.get(1));
            press(BACK);
        }
    }

    /** Reset was behind the whole list. */
    @Test
    public void theWayToResetIsOverTheTop() {
        press(DOWN, DOWN, DOWN, RIGHT);
        hold();
        press(DOWN, OK, BACK);
        assertThat(raw()).isNotNull();
        press(UP, UP, UP, UP, LEFT, OK, UP, UP, UP);
        assertThat(line()).isEqualTo("reset");
        press(OK, BACK);
        assertThat(raw()).isNull();
        assertThat(card()).contains("projection");
    }

    // ------------------------------------------------------------------ what is stored
    /** A menu of an older image with network and theme as circles: a look at the editor leaves it as it was written. */
    @Test
    public void lookingAtTheEditorWritesNothing() {
        String old = "{\"v\": 1, \"density\": \"tiles\", \"items\": [{\"id\": \"network\", \"as\": \"round\"}, {\"id\": \"theme\", \"as\": \"round\"}, {\"id\": \"edit\", \"as\": \"round\"},"
                + " {\"id\": \"general\", \"as\": \"round\"}, {\"id\": \"picture\", \"as\": \"wide\"}], \"seen\": [\"eye\"]}";
        Settings.Secure.putString(app.getContentResolver(), STORED, old);
        screen.menu.dismiss();
        MenuOnScreen.idle(1_000);
        screen.show(null);
        assertThat(card()).containsExactly("edit", "general", "picture", "network", "theme").inOrder();
        press(UP, OK, BACK);
        assertThat(editing()).isFalse();
        assertThat(raw()).isEqualTo(old);
    }

    /** "To the quick menu" of the Lumen Store. */
    @Test
    public void aRowOfTheStoreAsksWhichTileItReplaces() {
        AddOnRows.install(new AddOnRows.Source() {
            @Override public List<AddOnRows.Item> items() { return List.of(new AddOnRows.Item(MODULE, ItemKind.TOGGLE, MenuSpec.PICTURE, true, false)); }
            @Override public CharSequence title(String key) { return "Speed"; }
            @Override public AddOnRows.Value value(Context c, String key) { return new AddOnRows.Value(true, null); }
            @Override public boolean press(Context c, String key) { return true; }
        });
        for (int answer : new int[] {BACK, OK}) {
            screen.close();
            start().show(MenuRequest.PIN_QUICK + MODULE);
            assertThat(editing()).isTrue();
            assertThat(tile()).isEqualTo("eye");
            press(answer);
            assertThat(editing()).isFalse();
            assertThat(screen.menu.isShowing()).isTrue();
            if (answer == BACK) assertThat(raw()).isNull();
        }
        assertThat(stored().has("eye")).isFalse();
        assertThat(stored().get(MODULE).as).isEqualTo(Presentation.SMALL);
        assertThat(tile()).isEqualTo(MODULE);
        assertThat(screen.tile(MODULE).active()).isTrue();
    }
}
