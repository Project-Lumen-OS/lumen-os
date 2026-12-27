// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.game.GamePrefs;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.panel.GmpfFeatures;
import org.lumen.projector.panel.HidlRows;
import org.lumen.projector.panel.LensMemoryActivity;
import org.lumen.projector.panel.LensMemoryPart;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.projector.panel.ProjectorMenu;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/**
 * The stored positions of the lens of the T10: the vendor's list, the way back to a position, and what waits until the lens
 * is there. The numbers of the calls are those of the tests (OwnCalls).
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlLensMemoryTest extends MenuSession {
    private static final String GO = "g2 1297", LIST = "g2 1301", WHERE = "g2 1304", AUTOFOCUS = "307", KEYSTONE = "326", FOCUS_MOTOR = "300";

    private final GmpfPart[] own = Parts.ALL.clone();
    private final ExecutorService api = Executors.newSingleThreadExecutor();
    private GmpfFeatures menu;

    public HidlLensMemoryTest() { super(new HidlFamily()); }

    @Before public void aT10WithTwoPositions() throws Exception {
        for (String kept : new String[] {"sMenu", "sStore"}) ReflectionHelpers.setStaticField(ProjectorMenu.class, kept, null);
        MenuOnScreen.install(app, Model.of("g0070").json);
        start("g0070");
        fresh(() -> {
            family.keepsAll();
            Vendor.OTHERS.put(LIST, "{\"count\":2,\"memories\":[{\"id\":1,\"name\":\"Sofa\"},{\"id\":3,\"name\":\"Wall\"}]}");
            Vendor.OTHERS.put(WHERE, "{\"curID\":3,\"isAtPosition\":true}");
        });
        Parts.ALL[0] = new LensMemoryPart();
        menu = HidlRows.menu(app);
        settled();
        order();
    }

    @After public void theOwnPartsAgain() {
        System.arraycopy(own, 0, Parts.ALL, 0, own.length);
        api.shutdownNow();
    }

    /** As the network API asks, on a thread of its own. */
    private <T> T asked(Callable<T> what) throws Exception {
        T answer = api.submit(what).get();
        settled();
        return answer;
    }

    /** The calls with these numbers since the last look. */
    private static List<String> sent(String... numbers) {
        return order().stream().filter(c -> Arrays.asList(numbers).contains(c.substring(0, c.indexOf('(')))).collect(Collectors.toList());
    }

    @Test public void theNetworkSeesTheVendorsListAndGoesToAPosition() throws Exception {
        assertThat(asked(menu::lensList).toString()).isEqualTo("[1:Sofa, 3:Wall] at 3");
        GamePrefs.keystoneFullFrame(app, "test");
        assertThat(asked(() -> menu.lensRecall(1)).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(GO)).containsExactly(GO + "(1)");
        assertWithMessage("a position has its own corners").that(new GamePrefs(app).fullFrame()).isFalse();
        Vendor.ANSWERS.put(GO, 0);
        assertThat(asked(() -> menu.lensRecall(1)).kind).isEqualTo(ResultKind.FAILED);
        Vendor.lose(GO + "(3)", 1);
        assertThat(asked(() -> menu.lensRecall(3)).kind).isEqualTo(ResultKind.FAILED);
        assertThat(asked(() -> menu.lensRecall(1000)).kind).isEqualTo(ResultKind.FAILED);
        assertWithMessage("no number that the vendor never gave").that(sent(GO)).containsExactly(GO + "(1)", GO + "(3) lost").inOrder();
    }

    /** The vendor has all the motors then, and focuses at the end. */
    @Test public void whileTheLensGoesNothingElseMovesIt() throws Exception {
        List<Integer> meanwhile = new ArrayList<>();
        Vendor.during(GO + "(1)", () -> {
            meanwhile.add(hal.focus().requestAutofocus());
            meanwhile.add(hal.focus().requestKeystone(false));
            hal.motor().start(1);
            hal.motor().stopAndWait(1_000);                       // the thread of the motor has had its turn, still during the move
        });
        assertThat(asked(() -> menu.lensRecall(1)).kind).isEqualTo(ResultKind.DONE);
        assertThat(meanwhile).containsExactly(HalController.REQ_BUSY, HalController.REQ_BUSY);
        run(2_000);
        assertThat(sent(AUTOFOCUS, KEYSTONE, FOCUS_MOTOR)).isEmpty();
        assertThat(hal.focus().requestAutofocus()).isEqualTo(HalController.REQ_OK);
    }

    @Test public void aPictureIn3dStaysWhereItIs() throws Exception {
        Vendor.ANSWERS.put("192", 2);
        Result no = asked(() -> menu.lensRecall(1));
        assertThat(no.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(no.reason).isEqualTo("lumen_m_original_3d");
        assertThat(menu.open(FeatureId.ZOOM_MEMORY, null)).isTrue();
        settled();
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        assertThat(sent(GO)).isEmpty();
    }

    @Test public void onlyWhatTheStockSendsGoesOut() throws Exception {
        Gmpf2Client g2 = hal.client2();
        String longest = "x".repeat(512);
        for (int id : new int[] {-1, 0, 1000}) {
            assertThrows(ExecutionException.class, () -> asked(() -> g2.lensPositionCreate(id, "{}")));
            assertThrows(ExecutionException.class, () -> asked(() -> g2.lensPositionUpdate(id, "{}")));
            assertThrows(ExecutionException.class, () -> asked(() -> g2.lensPositionDelete(id)));
            assertThrows(ExecutionException.class, () -> asked(() -> g2.lensPositionGo(id)));
        }
        for (String text : new String[] {null, longest + "x"}) assertThrows(ExecutionException.class, () -> asked(() -> g2.lensPositionCreate(1, text)));
        assertThat(sent(GO, "g2 1298", "g2 1299", "g2 1300")).isEmpty();
        asked(() -> g2.lensPositionCreate(1, longest));
        asked(() -> g2.lensPositionUpdate(999, "{}"));
        asked(() -> g2.lensPositionDelete(999));
        assertThat(sent("g2 1298", "g2 1299", "g2 1300")).containsExactly("g2 1299(1, " + longest + ")", "g2 1298(999, {})", "g2 1300(999)").inOrder();
    }

    @Test public void theRowOpensThePage() {
        assertThat(menu.open(FeatureId.ZOOM_MEMORY, null)).isTrue();
        settled();
        Intent page = shadowOf(app).getNextStartedActivity();
        assertThat(page.getComponent().getClassName()).isEqualTo(LensMemoryActivity.class.getName());
    }
}
