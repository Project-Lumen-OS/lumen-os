// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.KeyEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.control.Projector;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.projector.ui.KeyTools;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.panel.Play6AdjustSession;
import org.lumen.projector.panel.Play6MenuParts;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The card of the four corners on a Play 6, recorded: its panel has 1920 x 1080 pixels, and its vendor bends the corners as it likes. */
@Config(shadows = FakeHwBlob.class)
public final class Play6CornersTest extends Play6Session {
    private static final int BLOB = 326, TOP_SPEED = 2, GAME_PICTURE = 4;

    @Override protected void vendor() {
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        Vendor.second = true;
        Vendor.otherwise = 1;
        Vendor.ANSWERS.put("647", 0);
        corners(0, 0, 1919, 0, 1919, 1079, 0, 1079);
    }

    @Override protected void install() { Play6AdjustSession.install(app); }

    private static void corners(int... xy) {
        ByteBuffer b = ByteBuffer.allocate(BLOB).order(ByteOrder.LITTLE_ENDIAN);
        int[] at = {2, 6, 42, 38};
        for (int i = 0; i < 4; i++) b.putShort(at[i], (short) xy[2 * i]).putShort(at[i] + 2, (short) xy[2 * i + 1]);
        Vendor.BYTES.put("186", b.array());
    }

    @Before public void connected() throws Exception {
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
        connect();
    }

    @After public void close() {
        OverlayHost.get(app).dismissAll(false);
        settle();
    }

    private void open() {
        new Play6MenuParts().corners(app);
        settle();
    }

    private void press(int code) {
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            if (OverlayHost.get(app).current() != null) OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(action, code));
        }
        settle();
    }

    @Test public void aSessionThatMovesACorner() {
        open();
        assertThat(order()).containsExactly("647()", "g2 125(1)", "586()", "573(2, 0)", "130()", "186(0)", "150(buffer)").inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactly("150(buffer)", "185(buffer)", "186(0)", "186(0)").inOrder();
        OverlayHost.get(app).dismissAll(false);
        settle();
        assertThat(order()).containsExactly("186(0)", "573(2, 1)", "g2 125(0)").inOrder();
        assertThat(GeometryOwner.busy()).isFalse();
    }

    /** The network API waits on a thread of its own. The calls are those of the card. */
    @Test public void aStepOfTheNetworkApiIsASessionWithoutACard() throws Exception {
        ProjectorFeatures.CornerMoves corners = new Play6MenuParts().features(app).corners();
        settle();
        order();
        Object[] got = new Object[3];
        Thread caller = new Thread(() -> {
            got[0] = corners.corners();
            got[1] = corners.cornerStep("bottom_right", "up", 1);
            got[2] = corners.corners();
        });
        caller.start();
        while (caller.isAlive()) {
            settle();
            caller.join(5);
        }
        assertThat(((Projector.Corners) got[0]).width).isEqualTo(1920);
        assertThat(((ProjectorFeatures.Result) got[1]).kind).isEqualTo(ResultKind.DONE);
        assertThat(((Projector.Corners) got[2]).y).isEqualTo(new int[] {0, 0, 1078, 1079});
        List<String> sent = order();
        assertThat(sent).containsAtLeast("186(0)", "647()", "g2 125(1)", "586()", "573(2, 0)", "185(buffer)", "573(2, 1)", "g2 125(0)").inOrder();
        assertThat(sent.stream().filter("185(buffer)"::equals).count()).isEqualTo(1);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    /** The reset of its zoom card; nobody knows what this vendor reports for the whole picture. */
    @Test public void aHeldGearResets() {
        open();
        order();
        assertThat(KeyTools.menuKey(true)).isTrue();
        settle();
        List<String> sent = order();
        assertThat(sent.get(0)).isEqualTo("207(0)");
        assertThat(sent.subList(sent.size() - 3, sent.size())).containsExactly("186(0)", "186(0)", "186(0)");
        assertThat(sent).doesNotContain("185(buffer)");
    }

    /** The game mode says that it is off; its picture may be on all the same. */
    private static void noGame() { Vendor.STRUCTS.put("g2 33", new int[] {1, 0, TOP_SPEED}); }

    @Test public void inATopSpeedGameNothingIsOpened() {
        noGame();
        Vendor.ANSWERS.put("666", GAME_PICTURE);
        Vendor.ANSWERS.put("647", TOP_SPEED);
        open();
        List<String> sent = order();                                              // after them the menu that is back reads its values
        assertThat(sent.subList(0, 3)).containsExactly("647()", "g2 33()", "666(0)").inOrder();
        assertThat(sent).containsNoneOf("g2 125(1)", "573(2, 0)", "186(0)");
    }

    /** The long calls have a thread of their own for each. */
    private List<String> keystone() throws InterruptedException {
        assertThat(Hal.requestKeystone(app)).isEqualTo(Hal.REQ_OK);
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals("p6-long")) t.join();
        settle();
        return order();
    }

    /** The stock has the rule of the corners for the auto keystone too, whoever asks for it. */
    @Test public void inATopSpeedGameNoAutoKeystoneStarts() throws Exception {
        noGame();
        Vendor.systemUi = 1;                                                      // the projector is past its start
        Vendor.bootAnim = 2;
        Vendor.ANSWERS.put("666", GAME_PICTURE);
        Vendor.ANSWERS.put("647", TOP_SPEED);
        assertThat(keystone()).containsExactly("390()", "394()", "647()", "g2 33()", "666(0)").inOrder();
        Vendor.ANSWERS.put("647", 1);
        assertThat(keystone()).containsExactly("390()", "394()", "647()", "326()").inOrder();
    }

    /** Nothing goes to IGmpf when IGmpf2 did not hear of the card. */
    @Test public void aLostOpeningCallIsTheLastOne() {
        Vendor.lose("g2 125(1)", 1);
        open();
        run(1_000);
        List<String> sent = order();
        assertThat(sent.subList(0, 2)).containsExactly("647()", "g2 125(1) lost").inOrder();
        assertThat(sent).containsNoneOf("g2 125(0)", "573(2, 0)", "186(0)");
    }

    private SharedPreferences file(String name) { return app.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE); }

    @Test public void whatAnOldVersionLeftIsSentOnce() throws Exception {
        file("p6_kst").edit().putBoolean("rt_paused", true).putBoolean("push_pull", true).commit();
        startApp();
        connect();
        run(5_100);
        assertThat(order()).containsExactly("573(2, 1)", "g2 125(0)").inOrder();
        assertThat(file("p6_kst").getAll()).isEmpty();
    }
}
