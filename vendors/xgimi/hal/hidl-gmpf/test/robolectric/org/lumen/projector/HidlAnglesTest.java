// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.provider.Settings;
import android.view.KeyEvent;

import org.junit.After;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Known;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.panel.GmpfCorners;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.ui.OverlayHost;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** The level angles and the fans for thin air on the RS 20 and the T10, over a vendor that keeps one byte for the keystone after a move and its pause (586), as theirs does. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlAnglesTest extends GmpfSession {
    private static final String T10 = "g0070", RS_20 = "g0063", Z9X = "g0082";
    private static final int FLAT = 1;

    private final List<MenuState> live = new ArrayList<>();
    private ProjectorFeatures menu;

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        ShadowProcess.setPid(4321);
        Vendor.second = true;
        Vendor.otherwise = 1;
        Vendor.ANSWERS.put("192", FLAT);
        Vendor.ANSWERS.put("193", 0);
        Vendor.ANSWERS.put("647", 0);
        Vendor.keeps("585", "586");
        Vendor.keeps("g2 117", "g2 116");
        Vendor.effect = call -> { if (call.startsWith("573(2, ")) Vendor.ANSWERS.put("586", GmpfFamily.argument(call, 1)); };
        ByteBuffer b = ByteBuffer.allocate(326).order(ByteOrder.LITTLE_ENDIAN);
        int[] at = {2, 6, 42, 38}, xy = {0, 0, 3839, 0, 3839, 2159, 0, 2159};
        for (int i = 0; i < 4; i++) b.putShort(at[i], (short) xy[2 * i]).putShort(at[i] + 2, (short) xy[2 * i + 1]);
        Vendor.BYTES.put("186", b.array());
        leans(359.5f, 2.25f);
        startProcess();
        assertThat(hal.isHandshakeDone()).isTrue();
        order();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    /** 262: roll and pitch, 0 to 360 degrees. */
    private static void leans(float roll, float pitch) { Vendor.STRUCTS.put("g2 262", new int[] {Float.floatToIntBits(roll), Float.floatToIntBits(pitch)}); }

    private void on(String code) throws Exception {
        Model model = Model.of(code);
        PictureModes.load(() -> Files.newInputStream(model.asset(PictureModes.ASSET)));
        MenuOnScreen.install(app, model.json);
        boot();
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        menu = Family.menu().features(app);
        settle();
        order();
    }

    @After public void close() {
        if (menu != null) page(null);
        OverlayHost.get(app).dismissAll(false);
        if (hal != null) settle();
    }

    private void page(String section) {
        ((ProjectorFeatures.Live) menu).onScreen(section, section == null ? null : live::add);
        settle();
    }

    private MenuState read() {
        MenuState[] got = new MenuState[1];
        menu.read(s -> got[0] = s);
        settle();
        return got[0];
    }

    private ProjectorFeatures.Result choose(FeatureId f, String value) {
        ProjectorFeatures.Result[] got = new ProjectorFeatures.Result[1];
        menu.set(f, value, r -> got[0] = r);
        settle();
        return got[0];
    }

    /** The calls around the angles and the keystone after a move since the last look. */
    private static List<String> sent() {
        List<String> out = new ArrayList<>();
        for (String c : order()) if (c.startsWith("573") || c.startsWith("585") || c.startsWith("g2 263")) out.add(c);
        return out;
    }

    @Test public void theT10HasBothAnglesAndItsKeystoneWaitsForThem() throws Exception {
        on(T10);
        page(MenuSpec.PICTURE);
        assertThat(order()).isEmpty();
        page(MenuSpec.KEYSTONE);
        assertThat(order()).containsExactly("586()", "573(2, 0)", "g2 263(1)", "g2 262()").inOrder();
        assertThat(live.get(0).get(FeatureId.KEYSTONE_ANGLE_H)).isEqualTo("-0.5°");
        assertThat(live.get(0).get(FeatureId.KEYSTONE_ANGLE_V)).isEqualTo("2.3°");
        run(10_000);
        List<String> held = order();
        assertThat(held.stream().filter("g2 262()"::equals).count()).isIn(com.google.common.collect.Range.closed(18L, 21L));
        assertThat(held.stream().filter("g2 263(1)"::equals).count()).isEqualTo(2);
        page(MenuSpec.PICTURE);
        assertThat(order()).containsExactly("g2 263(0)", "573(2, 1)").inOrder();
        run(6_000);
        assertThat(order()).isEmpty();
    }

    /** Its real-time keystone shows no pattern, and its stock lets it run while the angles are read. */
    @Test public void theRs20KeepsItsRealTimeKeystoneRunning() throws Exception {
        on(RS_20);
        page(MenuSpec.KEYSTONE);
        page(null);
        assertThat(sent()).containsExactly("g2 263(1)", "g2 263(0)").inOrder();
        assertThat(live).isNotEmpty();
    }

    @Test public void aStockWithoutTheAnglesIsAskedForNone() throws Exception {
        on(Z9X);
        page(MenuSpec.KEYSTONE);
        read();
        run(6_000);
        assertThat(order()).containsNoneOf("g2 262()", "g2 263(1)", "g2 116()");
    }

    @Test public void aVendorWithoutAReadingHasNoAngle() throws Exception {
        on(T10);
        Vendor.ANSWERS.put("g2 262", 0);
        page(MenuSpec.KEYSTONE);
        run(1_000);
        assertThat(live).isEmpty();
        Vendor.ANSWERS.put("g2 262", 1);
        run(1_000);
        assertWithMessage("the sensor is there later").that(live).isNotEmpty();
    }

    /** The vendor says that the paused keystone is off. The row is on the same page and has to say what the user has chosen. */
    @Test public void theSwitchOfTheKeystoneIsNotThePause() throws Exception {
        on(T10);
        assertThat(read().on(FeatureId.KEYSTONE_ON_MOVE)).isTrue();
        page(MenuSpec.KEYSTONE);
        assertThat(read().on(FeatureId.KEYSTONE_ON_MOVE)).isTrue();
        assertThat(toggles()).contains("MOVE_AK=true");
        sent();
        ProjectorFeatures.Result r = choose(FeatureId.KEYSTONE_ON_MOVE, "off");
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
        assertThat(r.after.on(FeatureId.KEYSTONE_ON_MOVE)).isFalse();
        page(null);
        assertWithMessage("the end of the page does not switch it on again").that(sent()).containsExactly("573(2, 1)", "585(0)", "g2 263(0)").inOrder();
        assertThat(read().on(FeatureId.KEYSTONE_ON_MOVE)).isFalse();
    }

    @Test public void aKeystoneThatIsOffStaysOff() throws Exception {
        on(T10);
        Vendor.ANSWERS.put("586", 0);
        page(MenuSpec.KEYSTONE);
        page(null);
        assertThat(sent()).containsExactly("g2 263(1)", "g2 263(0)").inOrder();
    }

    /** The card of the corners comes over the menu before the menu has closed. It needs the pause until it ends. */
    @Test public void theCornersKeepThePauseThatTheAnglesBegan() throws Exception {
        on(T10);
        page(MenuSpec.KEYSTONE);
        GmpfCorners.open(app, null);
        settle();
        sent();
        page(null);
        assertThat(sent()).containsExactly("g2 263(0)");
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            if (OverlayHost.get(app).current() != null) OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(action, KeyEvent.KEYCODE_BACK));
        }
        settle();
        run(1_000);
        assertThat(sent()).containsExactly("573(2, 1)");
        assertThat(Vendor.answer("586")).isEqualTo(1);
    }

    @Test public void thePauseOfADeadProcessEndsWithTheNextOne() throws Exception {
        on(T10);
        page(MenuSpec.KEYSTONE);
        GmpfCorners.install(app);
        startProcess();
        run(10_000);
        assertThat(sent()).contains("573(2, 1)");
        assertThat(OwedStore.calls(app).owed("angles_ak_paused")).isFalse();
    }

    // ------------------------------------------------------------------ the autofocus
    /** The T10 has a switch each for the start and for a move, and the smart autofocus of the others would write both. */
    @Test public void theAutofocusOfTheT10HasTwoSwitches() throws Exception {
        on(T10);
        FeatureId[] rows = {FeatureId.FOCUS_ON_POWER, FeatureId.FOCUS_ON_MOVE};
        String[] get = {"303", "588"}, set = {"302", "587"};
        for (int i = 0; i < rows.length; i++) {
            Vendor.keeps(set[i], get[i]);
            Vendor.ANSWERS.put(get[i], 0);
            assertThat(read().on(rows[i])).isFalse();
            order();
            assertThat(choose(rows[i], "on").kind).isEqualTo(ResultKind.DONE);
            assertThat(order().get(0)).isEqualTo(set[i] + "(1)");
            assertThat(read().on(rows[i])).isTrue();
        }
        Vendor.keepsNothing();
        assertWithMessage("what the vendor does not keep is not done").that(choose(FeatureId.FOCUS_ON_POWER, "off").kind).isEqualTo(ResultKind.FAILED);
    }

    @Test public void aModelWithTheSmartAutofocusIsNotAskedForThem() throws Exception {
        for (String m : new String[] {Z9X, RS_20}) {
            on(m);
            read();
            for (String c : order()) assertWithMessage(m).that(c.startsWith("303(") || c.startsWith("588(")).isFalse();
        }
    }

    // ------------------------------------------------------------------ the fans
    /** The vendor keeps the switch itself, so a start of the app and a new vendor process bring no write. */
    @Test public void highAltitudeIsWrittenByThePressAlone() throws Exception {
        on(T10);
        Vendor.ANSWERS.put("g2 116", 0);
        assertThat(read().on(FeatureId.SETTINGS_HIGH_ALTITUDE)).isFalse();
        order();
        assertThat(choose(FeatureId.SETTINGS_HIGH_ALTITUDE, "on").kind).isEqualTo(ResultKind.DONE);
        assertThat(order().get(0)).isEqualTo("g2 117(1)");
        Vendor.keepsNothing();
        assertWithMessage("a yes of the vendor is not enough").that(choose(FeatureId.SETTINGS_HIGH_ALTITUDE, "off").kind).isEqualTo(ResultKind.FAILED);
        order();
        startProcess();
        run(15_000);
        for (String c : order()) assertThat(c).doesNotContain("g2 117");
        assertThat(read().on(FeatureId.SETTINGS_HIGH_ALTITUDE)).isTrue();
    }

    @Test public void aVendorThatDoesNotSayHasNoRow() throws Exception {
        on(T10);
        Vendor.lose("g2 116()", 1);
        assertThat(read().known(FeatureId.SETTINGS_HIGH_ALTITUDE)).isEqualTo(Known.ABSENT);
        read();
        Vendor.lose("g2 116()", 1);
        assertWithMessage("it is there, and did not answer").that(read().known(FeatureId.SETTINGS_HIGH_ALTITUDE)).isEqualTo(Known.FAILED);
    }
}
