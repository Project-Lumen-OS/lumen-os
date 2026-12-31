// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.panel.MenuOnScreen.BACK;
import static org.lumen.projector.panel.MenuOnScreen.DOWN;
import static org.lumen.projector.panel.MenuOnScreen.LEFT;
import static org.lumen.projector.panel.MenuOnScreen.OK;
import static org.lumen.projector.panel.MenuOnScreen.RIGHT;

import android.app.Application;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.quick.Presentation;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.menu.quick.QuickLayoutJson;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The pencil with the keys of the remote: a setting comes on the card, gets another look, goes again, and a restart finds the card as it was left. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class QuickEditModeTest {
    private static final String STORED = "lumen_quick_menu", MEMC = "picture.memc", BLACK = "picture.dynamic_black";

    private Application app;
    private final TestProjector device = new TestProjector(FeatureId.PICTURE_MODE, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.SOUND_MODE);
    private MenuOnScreen screen;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.memc\": {\"options\": [\"off\", \"low\", \"high\"], \"ordered\": true},"
                + " \"picture.dynamic_black\": {}, \"sound.mode\": {\"options\": [\"music\", \"movie\"]}");
        device.holds.put(FeatureId.PICTURE_MODE, "movie");
        device.holds.put(FeatureId.PICTURE_MEMC, "off");
        device.holds.put(FeatureId.PICTURE_DYNAMIC_BLACK, "off");
        device.holds.put(FeatureId.SOUND_MODE, "music");
        start();
    }

    /** A new process of the app. */
    private void start() { screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread())).show(null); }

    @After
    public void close() { screen.close(); }

    private QuickEditSheet sheet() { return MenuOnScreen.all(screen.root(), QuickEditSheet.class).get(0); }

    private boolean editing() { return !MenuOnScreen.all(screen.root(), QuickEditSheet.class).isEmpty(); }

    private QuickEditSheet.Pick pick(String key) {
        QuickEditSheet.Pick p = sheet().pick(key);
        assertThat(p).isNotNull();
        return p;
    }

    /** OK on a line of the sheet. */
    private void ok(String key) {
        assertThat(pick(key).requestFocus()).isTrue();
        screen.press(OK);
        MenuOnScreen.idle(500);
    }

    private void edit() {
        assertThat(screen.tile(QuickCatalog.EDIT).requestFocus()).isTrue();
        screen.press(OK);
        MenuOnScreen.idle(500);
        assertThat(editing()).isTrue();
    }

    private QuickLayout stored() { return QuickLayoutJson.parse(Settings.Secure.getString(app.getContentResolver(), STORED)); }

    private List<String> card() {
        List<String> out = new ArrayList<>();
        for (CardTile t : MenuOnScreen.all(screen.root(), CardTile.class)) out.add(t.key);
        return out;
    }

    @Test
    public void aSettingComesOnTheCardAndIsThereAfterARestart() {
        assertThat(card()).containsNoneOf(MEMC, BLACK);
        edit();
        assertThat(pick(MEMC).badge).isEqualTo(QuickEditSheet.Pick.Badge.ADD);
        ok(MEMC);                                              // on the card, and the arrows would move it
        assertThat(card()).contains(MEMC);
        screen.press(OK);                                      // it stays where it is
        MenuOnScreen.idle(500);
        assertThat(pick(MEMC).badge).isEqualTo(QuickEditSheet.Pick.Badge.IN_MENU);
        ok(BLACK);
        screen.press(OK);
        MenuOnScreen.idle(500);
        screen.press(BACK);
        MenuOnScreen.idle(500);
        assertThat(editing()).isFalse();
        assertThat(stored().has(MEMC)).isTrue();
        assertThat(stored().indexOf(MEMC)).isLessThan(stored().indexOf(BLACK));

        assertThat(screen.tile(MEMC).requestFocus()).isTrue();
        screen.press(OK);
        MenuOnScreen.idle(1_000);
        assertThat(device.sent).containsExactly("picture.memc=low");
        screen.close();
        start();
        assertThat(card()).containsAtLeast(MEMC, BLACK).inOrder();
        assertThat(screen.tile(MEMC).value().toString()).isEqualTo(app.getString(R.string.lumen_m_panel_low));
    }

    @Test
    public void theInspectorChangesTheLookAndTakesTheItemAway() {
        edit();
        ok(MEMC);
        screen.press(OK);
        MenuOnScreen.idle(500);
        ok(MEMC);                                              // in the menu: its looks
        assertThat(pick("look." + Presentation.WIDE.token).checked).isTrue();
        ok("look." + Presentation.SMALL.token);
        assertThat(pick("look." + Presentation.SMALL.token).checked).isTrue();
        ok("remove");
        assertThat(card()).doesNotContain(MEMC);
        assertThat(pick(MEMC).badge).isEqualTo(QuickEditSheet.Pick.Badge.ADD);
        screen.press(BACK);
        MenuOnScreen.idle(500);
        assertThat(editing()).isFalse();
        assertThat(stored() == null || !stored().has(MEMC)).isTrue();
    }

    /** No card of a look is squeezed and none lies over another one, also when it is alone in its line: a slider has three. */
    @Test
    public void theLooksStandSideBySide() {
        String volume = FeatureId.SOUND_VOLUME.id;
        edit();
        ok(volume);
        screen.press(OK);
        MenuOnScreen.idle(500);
        ok(volume);
        List<android.graphics.Rect> cards = new ArrayList<>();
        for (Presentation p : Presentation.values()) {
            QuickEditSheet.Pick look = sheet().pick("look." + p.token);
            if (look == null) continue;
            android.graphics.Rect r = new android.graphics.Rect(0, 0, look.getWidth(), look.getHeight());
            sheet().offsetDescendantRectToMyCoords(look, r);
            assertThat(r.height()).isAtLeast(90);
            for (android.graphics.Rect other : cards) assertThat(android.graphics.Rect.intersects(r, other)).isFalse();
            cards.add(r);
        }
        assertThat(cards.size()).isAtLeast(3);
    }

    /** BACK while an item is moved puts it back, and the arrows move it. */
    @Test
    public void aMoveIsTakenBackWithBack() {
        edit();
        ok(MEMC);
        screen.press(OK);
        MenuOnScreen.idle(500);
        ok(BLACK);
        List<String> before = card();
        screen.press(LEFT);
        MenuOnScreen.idle(300);
        assertThat(card()).isNotEqualTo(before);
        screen.press(BACK);                                    // it came with this move and goes with it
        MenuOnScreen.idle(500);
        assertThat(card()).doesNotContain(BLACK);
        assertThat(editing()).isTrue();
    }

    @Test
    public void theResetGivesTheDefaultCardAndStoresNothing() {
        List<String> card = card();
        edit();
        ok(MEMC);
        screen.press(OK, BACK);
        MenuOnScreen.idle(500);
        assertThat(card()).contains(MEMC);
        edit();
        ok("reset");
        screen.press(BACK);
        MenuOnScreen.idle(500);
        assertThat(Settings.Secure.getString(app.getContentResolver(), STORED)).isNull();
        assertThat(card()).isEqualTo(card);
    }

    /** RIGHT behind the last tile goes to the sheet, LEFT back to the card. */
    @Test
    public void theArrowsGoBetweenTheCardAndTheSheet() {
        edit();
        assertThat(screen.tile("general").requestFocus()).isTrue();
        screen.press(RIGHT);
        assertThat(sheet().findFocus()).isNotNull();
        screen.press(LEFT);
        for (int i = 0; i < 3 && sheet().findFocus() != null; i++) screen.press(LEFT);
        assertThat(sheet().findFocus()).isNull();
        screen.press(DOWN);
        assertThat(editing()).isTrue();
    }

    /** A setting that a rule hides now keeps its tile, grey and without an effect, and the card its place for it. */
    @Test
    public void aTileOfARowThatIsHiddenNowDoesNothing() {
        Settings.Secure.putString(app.getContentResolver(), STORED, "{\"v\": 1, \"density\": \"tiles\", \"items\": [{\"id\": \"edit\", \"as\": \"round\"},"
                + " {\"id\": \"general\", \"as\": \"round\"}, {\"id\": \"picture.memc\", \"as\": \"wide\"}, {\"id\": \"picture.no_such\", \"as\": \"wide\"}], \"seen\": []}");
        screen.close();
        device.extra = b -> b.hide(FeatureId.PICTURE_MEMC);
        start();
        assertThat(card()).containsExactly("edit", "general", MEMC);
        assertThat(screen.tile(MEMC).getAlpha()).isLessThan(1f);
        assertThat(screen.tile(MEMC).requestFocus()).isTrue();
        screen.press(OK);
        MenuOnScreen.idle(1_000);
        assertThat(device.sent).isEmpty();
        device.extra = b -> { };
        screen.refresh();
        assertThat(screen.tile(MEMC).getAlpha()).isEqualTo(1f);
    }
}
