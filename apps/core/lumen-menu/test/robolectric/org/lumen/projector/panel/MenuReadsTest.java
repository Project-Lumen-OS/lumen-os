// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.projector.R;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.ToggleRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * The menu itself (MenuController with its pages, popups and window) over a device that answers when the test says so:
 * the rows show what the device last said, never an older answer that comes late and never a wish of the user, and a
 * feature is there only when the profile names it, the adapter has it and the unit can use it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MenuReadsTest {
    /** The game mode's row on the full game page; the section alone opens its popup. */
    private static final String GAME_ROW = MenuRequest.ROW + FeatureId.GAME_MODE.id;

    private Application app;
    private final Device device = new Device();
    /** What the menu said to the user, and the writes it told the Store modules about (FeatureWatch). */
    private final List<String> said = new ArrayList<>(), told = new ArrayList<>();

    /** The adapter of a projector: every read and write waits for the test. */
    private static final class Device implements ProjectorFeatures {
        final Set<FeatureId> implemented = EnumSet.of(FeatureId.PICTURE_MODE, FeatureId.GAME_MODE);
        final List<Consumer<MenuState>> reads = new ArrayList<>();
        final List<String> writes = new ArrayList<>();
        final List<Consumer<Result>> written = new ArrayList<>();
        final List<FeatureId> asked = new ArrayList<>();
        boolean usable = true;

        @Override public Set<FeatureId> implemented() { return implemented; }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) { reads.add(cb); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { writes.add(f.id + "=" + value); written.add(cb); }
        @Override public void run(FeatureId action, Consumer<Result> cb) { throw new AssertionError("no action is pressed"); }
        @Override public boolean open(FeatureId screen, Runnable onClosed) { throw new AssertionError("no screen is opened"); }

        @Override public boolean available(FeatureId f) {
            asked.add(f);
            return f != FeatureId.EYE || usable;
        }

        /** Every read that waits now gets this answer. */
        void answerAll(MenuState st) {
            List<Consumer<MenuState>> all = new ArrayList<>(reads);
            reads.clear();
            for (Consumer<MenuState> r : all) r.accept(st);
        }
    }

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        FeatureWatch.listen((feature, value) -> told.add(feature + "=" + value));
    }

    @After
    public void close() {
        FeatureWatch.listen(null);
        OverlayPanelHost.get(app).dismissAll();
        idle(2_000);
    }

    /** The menu's own windows, its notes written down. */
    private PanelHost windows() {
        PanelHost own = OverlayPanelHost.get(app);
        return (PanelHost) Proxy.newProxyInstance(PanelHost.class.getClassLoader(), new Class<?>[] {PanelHost.class}, (proxy, m, args) -> {
            if (!m.getName().equals("note")) return m.invoke(own, args);
            said.add(args[args.length - 1].toString());
            return null;
        });
    }

    private static MenuState state(String picture, String game) {
        return MenuState.builder().put(FeatureId.PICTURE_MODE, picture).put(FeatureId.GAME_MODE, game).format(HdrFormat.SDR).build();
    }

    /** The menu of a projector whose profile has these game modes, and the eye protection when {@code eye}. */
    private MenuController menu(String gameModes, boolean eye) throws Exception { return menu(gameModes, eye, ""); }

    /** The same with {@code more} features in the profile. */
    private MenuController menu(String gameModes, boolean eye, String more) throws Exception {
        String profile = "{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {"
                + "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"game.mode\": {\"options\": [" + gameModes + "]}"
                + (eye ? ", \"eye\": {\"options\": [\"off\", \"on\"]}" : "") + more
                + "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}";
        File assets = File.createTempFile("profile", ".zip", app.getCacheDir());     // the last one added is the one read
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/" + MenuController.PROFILE_ASSET));
            z.write(profile.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertThat(app.getAssets().addAssetPath(assets.getPath())).isGreaterThan(0);
        MenuController m = new MenuController(app, AppStore.of(app, device, new OneThread()), null, windows());
        idle(0);
        return m;
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** The page on screen. */
    private List<View> page() { return ((MenuView) OverlayPanelHost.get(app).current()).currentPage().rows(); }

    private <T extends View> List<T> rows(Class<T> type) {
        List<T> out = new ArrayList<>();
        for (View v : page()) if (type.isInstance(v)) out.add(type.cast(v));
        return out;
    }

    /** Which rows of the open list are marked. */
    private List<Boolean> marks() {
        List<Boolean> out = new ArrayList<>();
        for (CheckRow r : rows(CheckRow.class)) out.add(r.isChecked());
        return out;
    }

    private static List<CardTile> tiles(View v) {
        List<CardTile> out = new ArrayList<>();
        if (v instanceof CardTile) out.add((CardTile) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(tiles(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    // ------------------------------------------------------------------ reads
    /** The user changed the input while the old one was still being read: its answer is dropped, the new one is read. */
    @Test
    public void aLateAnswerDoesNotReplaceTheNewerOne() throws Exception {
        MenuController m = menu("\"off\", \"on\"", false);
        m.show(MenuSpec.PICTURE);
        m.refresh();
        device.answerAll(state("standard", "off"));
        assertThat(marks()).containsExactly(false, false).inOrder();
        device.answerAll(state("movie", "off"));
        assertThat(marks()).containsExactly(false, true).inOrder();
    }

    /** Two inputs later: an answer in between shows nothing, and what the newest read does not know is not kept from before. */
    @Test
    public void anOldAnswerIsNotShownWhileANewerReadIsOnItsWay() throws Exception {
        MenuController m = menu("\"off\", \"on\"", false);
        m.show(MenuSpec.PICTURE);
        device.answerAll(state("standard", "off"));
        assertThat(marks()).containsExactly(true, false).inOrder();
        m.refresh();
        m.refresh();
        device.answerAll(state("movie", "on"));
        assertThat(marks()).containsExactly(true, false).inOrder();
        device.answerAll(state(null, "off"));
        assertThat(marks()).containsExactly(false, false).inOrder();
    }

    /** Every read fills the page again. Its rows stay where they are, or the choice in the focus blinks with each of them. */
    @Test
    public void newValuesDoNotTakeTheRowsOut() throws Exception {
        MenuController m = menu("\"off\", \"on\", \"fast\"", false);
        for (String place : new String[] {MenuSpec.PICTURE, GAME_ROW}) {
            m.show(place);
            device.answerAll(state("standard", "off"));
            idle(2_000);
            View row = place.equals(GAME_ROW) ? rows(ChoiceRow.class).get(0) : rows(CheckRow.class).get(1);      // a list without a key press goes to the mode of now
            assertThat(row.requestFocus()).isTrue();
            List<String> seen = new ArrayList<>();
            row.setOnFocusChangeListener((v, focused) -> seen.add("focus " + focused));
            row.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { seen.add("in"); }

                @Override public void onViewDetachedFromWindow(View v) { seen.add("out"); }
            });
            m.refresh();
            device.answerAll(state("movie", "on"));
            idle(2_000);
            assertThat(seen).isEmpty();
            assertThat(row.isFocused()).isTrue();
            if (!place.equals(GAME_ROW)) assertThat(marks()).containsExactly(false, true).inOrder();
        }
    }

    // ------------------------------------------------------------------ what the unit has
    @Test
    public void eyeProtectionNeedsTheProfileTheAdapterAndTheUnit() throws Exception {
        device.implemented.add(FeatureId.EYE);
        assertThat(eyeTile(menu("\"off\", \"on\"", false))).isFalse();
        assertThat(device.asked).doesNotContain(FeatureId.EYE);              // not in the profile: the unit is not even asked
        assertThat(eyeTile(menu("\"off\", \"on\"", true))).isTrue();
        device.usable = false;
        assertThat(eyeTile(menu("\"off\", \"on\"", true))).isFalse();
        device.usable = true;
        device.implemented.remove(FeatureId.EYE);
        device.asked.clear();
        assertThat(eyeTile(menu("\"off\", \"on\"", true))).isFalse();
        assertThat(device.asked).doesNotContain(FeatureId.EYE);
    }

    /** Its tile stands on the card. */
    private boolean eyeTile(MenuController m) {
        m.show((String) null);
        boolean tile = false;
        for (CardTile t : tiles(OverlayPanelHost.get(app).current().rootView())) tile |= FeatureId.EYE.id.equals(t.key);
        m.dismiss();
        idle(2_000);
        return tile;
    }

    // ------------------------------------------------------------------ writes
    /** The row of the full page and the list of the popup are two views of one setting: both follow the device. */
    @Test
    public void theFullPageAndThePopupShowWhatTheDeviceTook() throws Exception {
        MenuController m = menu("\"off\", \"on\", \"fast\"", false);
        m.show(GAME_ROW);
        device.answerAll(state("standard", "off"));
        ChoiceRow row = rows(ChoiceRow.class).get(0);
        assertThat(row.getSelected()).isEqualTo(0);
        row.step(1, 0);
        row.step(1, 0);
        idle(MenuController.CHOICE_COMMIT_MS);
        assertThat(device.writes).containsExactly("game.mode=fast");

        m.show(MenuSpec.GAME);
        assertThat(marks()).containsExactly(true, false, false).inOrder();    // not taken yet
        assertThat(told).isEmpty();
        device.written.get(0).accept(ProjectorFeatures.Result.done(state("standard", "fast")));
        assertThat(marks()).containsExactly(false, false, true).inOrder();

        // refused: the device stays where it is, and so does the list
        rows(CheckRow.class).get(0).activate();
        assertThat(device.writes).containsExactly("game.mode=fast", "game.mode=off").inOrder();
        device.written.get(1).accept(ProjectorFeatures.Result.refused("lumen_m_toast_failed", state("standard", "fast")));
        assertThat(marks()).containsExactly(false, false, true).inOrder();
        assertThat(said).containsExactly("lumen_m_toast_failed");
        assertThat(told).containsExactly("game.mode=fast");

        // taken without a word about the new state: the menu asks
        while (!device.reads.isEmpty()) device.answerAll(state("standard", "fast"));
        rows(CheckRow.class).get(0).activate();
        device.written.get(2).accept(ProjectorFeatures.Result.done(null));
        assertThat(device.reads).hasSize(1);
        assertThat(marks()).containsExactly(false, false, true).inOrder();
        device.answerAll(state("standard", "off"));
        assertThat(marks()).containsExactly(true, false, false).inOrder();
        assertThat(told).containsExactly("game.mode=fast", "game.mode=off").inOrder();
        m.show(GAME_ROW);
        assertThat(rows(ChoiceRow.class).get(0).getSelected()).isEqualTo(0);
    }

    /**
     * A setting that the app keeps itself is no write to the device, and Lumen Core hears of it all the same: what follows
     * such a row (Picture HUD was one) worked only after a restart.
     */
    @Test
    public void lumenCoreHearsOfTheMenusOwnSettingsToo() throws Exception {
        org.robolectric.shadows.ShadowSystemProperties.override(org.lumen.privacy.StatisticsConsent.APPS_PROP, app.getPackageName());
        MenuController m = menu("\"off\", \"on\"", false, ", \"" + FeatureId.SETTINGS_NO_CONTACT.id + "\": {}");
        m.show(MenuRequest.ROW + FeatureId.SETTINGS_NO_CONTACT.id);
        device.answerAll(state("standard", "off"));
        ToggleRow row = null;
        for (ToggleRow r : rows(ToggleRow.class)) if (FeatureId.SETTINGS_NO_CONTACT.id.equals(r.key())) row = r;
        assertThat(row).isNotNull();
        row.activate();
        assertThat(device.writes).isEmpty();
        assertThat(told).containsExactly("settings.no_contact=on");
        device.answerAll(state("standard", "off"));
        row.activate();
        assertThat(told).containsExactly("settings.no_contact=on", "settings.no_contact=off").inOrder();
    }

    /** The voice assistant keeps its rows itself: they are there while it is, and none of their writes is one to the device. */
    @Test
    public void theRowsOfTheVoiceAreTheAssistants() throws Exception {
        assertThat(new ModuleScreens(app, MenuProfile.parse("{}")).available(FeatureId.VOICE_SPEAK)).isFalse();
        List<String> kept = new ArrayList<>();
        VoiceRows.install(new VoiceRows.Owner() {
            @Override public boolean available(android.content.Context c) { return true; }
            @Override public String get(android.content.Context c, FeatureId f) { return kept.isEmpty() ? "on" : "off"; }
            @Override public boolean set(android.content.Context c, FeatureId f, String value) { return kept.add(f.id + "=" + value); }
            @Override public boolean openKey(android.content.Context c) { return false; }
        });
        try {
            MenuController m = menu("\"off\", \"on\"", false, ", \"voice.speak\": {}");
            m.show(MenuRequest.ROW + FeatureId.VOICE_SPEAK.id);
            device.answerAll(state("standard", "off"));
            ToggleRow row = null;
            for (ToggleRow r : rows(ToggleRow.class)) if (FeatureId.VOICE_SPEAK.id.equals(r.key())) row = r;
            assertThat(row).isNotNull();
            row.activate();
            assertThat(kept).containsExactly("voice.speak=off");
            assertThat(told).containsExactly("voice.speak=off");
            assertThat(device.writes).isEmpty();
        } finally {
            VoiceRows.install(null);
        }
    }

    /**
     * Lumen Core from the Store in an image from before the common choice: no switch for no contact, which the Store and
     * the updater there would not obey, and the statistics row shows an updater that pings and tells it the user's no.
     */
    @Test
    public void anOlderImageGetsNoSwitchThatItsAppsWouldNotObey() {
        org.robolectric.shadows.ShadowSystemProperties.override(org.lumen.privacy.StatisticsConsent.APPS_PROP, "");
        List<Boolean> updater = new ArrayList<>();
        org.lumen.privacy.OlderImage.teller(updater::add);
        org.lumen.privacy.OlderImage.updater(org.lumen.privacy.OlderImage.Updater.ON);
        try {
            ModuleScreens rows = new ModuleScreens(app, MenuProfile.parse("{}"));
            List<ResultKind> written = new ArrayList<>();
            assertThat(rows.available(FeatureId.SETTINGS_NO_CONTACT)).isFalse();
            rows.set(FeatureId.SETTINGS_NO_CONTACT, "on", r -> written.add(r.kind));
            assertThat(rows.available(FeatureId.SETTINGS_STATS)).isTrue();
            assertThat(rows.value(FeatureId.SETTINGS_STATS)).isEqualTo("on");
            rows.set(FeatureId.SETTINGS_STATS, "off", r -> written.add(r.kind));
            assertThat(written).containsExactly(ResultKind.FAILED, ResultKind.DONE).inOrder();
            assertThat(updater).containsExactly(false);
            assertThat(rows.value(FeatureId.SETTINGS_STATS)).isEqualTo("off");
        } finally {
            org.lumen.privacy.OlderImage.teller(null);
            org.lumen.privacy.OlderImage.updater(null);
        }
    }

    /** A list that opened before its value was read moves to the marked row, until the user has pressed a key. */
    @Test
    public void aListOpensOnTheModeThatIsSet() throws Exception {
        MenuController m = menu("\"off\", \"on\", \"fast\"", false);
        m.show(MenuSpec.PICTURE);
        idle(1_000);
        device.answerAll(state("movie", "off"));
        idle(1_000);
        assertThat(focused()).isEqualTo(1);
        View window = OverlayPanelHost.get(app).current().rootView().getRootView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP));
        rows(CheckRow.class).get(0).requestFocus();                           // where Android takes the key
        idle(1_000);
        assertThat(focused()).isEqualTo(0);
        m.refresh();
        device.answerAll(state("movie", "off"));
        idle(1_000);
        assertThat(focused()).isEqualTo(0);
    }

    private int focused() {
        List<CheckRow> all = rows(CheckRow.class);
        for (int i = 0; i < all.size(); i++) if (all.get(i).isFocused()) return i;
        return -1;
    }

    /** Eye protection of a model with a switch only: OK on its tile switches it, by what the device last said. */
    @Test
    public void theEyeTileSwitches() throws Exception {
        device.implemented.add(FeatureId.EYE);
        MenuController m = menu("\"off\", \"on\"", true);
        m.show((String) null);
        press(FeatureId.EYE.id);
        assertThat(device.writes).isEmpty();                                  // not read yet: never a guess
        while (!device.reads.isEmpty()) device.answerAll(MenuState.builder().put(FeatureId.EYE, "off").build());
        press(FeatureId.EYE.id);
        assertThat(device.writes).containsExactly("eye=on");
        device.written.get(0).accept(ProjectorFeatures.Result.done(MenuState.builder().put(FeatureId.EYE, "on").build()));
        press(FeatureId.EYE.id);
        assertThat(device.writes).containsExactly("eye=on", "eye=off").inOrder();
        assertThat(OverlayPanelHost.get(app).current().isShowing()).isTrue();
    }

    private void press(String tile) {
        for (CardTile t : tiles(OverlayPanelHost.get(app).current().rootView())) {
            if (!tile.equals(t.key)) continue;
            t.requestFocus();
            t.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
            t.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER, new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        }
        idle(500);
    }

    /** Off and on are one switch, in the popup too: no list of two. */
    @Test
    public void aGameModeOfTwoIsASwitch() throws Exception {
        MenuController m = menu("\"off\", \"on\"", false);
        m.show(MenuSpec.GAME);
        device.answerAll(state("standard", "off"));
        assertThat(rows(CheckRow.class)).isEmpty();
        assertThat(rows(ToggleRow.class)).hasSize(1);
        ToggleRow row = rows(ToggleRow.class).get(0);
        assertThat(row.isChecked()).isFalse();
        row.activate();
        assertThat(device.writes).containsExactly("game.mode=on");
        device.written.get(0).accept(ProjectorFeatures.Result.done(state("standard", "on")));
        assertThat(row.isChecked()).isTrue();
        assertThat(row.isPending()).isFalse();
    }
}
