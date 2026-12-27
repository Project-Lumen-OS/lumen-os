// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What a page of the corners or of the rotation tells the vendor around its own calls, in the order of each stock page. */
public final class GeometrySessionTest {
    private static final String SCREEN_ON = "pushPullScreenState[1]", SCREEN_OFF = "pushPullScreenState[0]", PAUSE = "moveAkTriggerSet[false]", RESUME = "moveAkTriggerSet[true]",
            ENTER = "kstPrepare[true, 0]", LEAVE = "kstPrepare[false, 0]";
    private static final int RUNS = 0, IDLE = 1;

    private final List<String> sent = new ArrayList<>();
    private final Set<String> lost = new HashSet<>();
    private boolean keystoneAfterAMove = true;
    private int speed, picture = 9;
    private int[] game = {IDLE, 0, 0};
    private final GeometryHal vendor = (GeometryHal) Proxy.newProxyInstance(GeometryHal.class.getClassLoader(), new Class<?>[] {GeometryHal.class}, (proxy, m, args) -> {
        switch (m.getName()) {
            case "moveAk": return keystoneAfterAMove;
            case "gameOption": return speed;
            case "gameProp": return game;
            case "pictureMode": return picture;
            default:
        }
        String call = m.getName() + Arrays.toString(args);
        sent.add(call);
        if (lost.contains(call)) throw new IOException("lost");
        return true;
    });

    @BeforeEach
    void aNewProcess() { GeometryOwed.install(GeometryOwed.memory()); }

    private GeometrySession opened(GeometrySession.Kind kind) throws Exception {
        GeometrySession s = new GeometrySession(vendor, kind);
        s.open();
        s.open();
        s.key();
        s.key();
        assertThat(sent).containsExactly(SCREEN_ON, PAUSE, ENTER).inOrder();
        sent.clear();
        return s;
    }

    @Test
    void eachPageClosesInTheOrderOfItsStock() throws Exception {
        GeometrySession corners = opened(GeometrySession.Kind.KEYSTONE);
        corners.close();
        assertThat(sent).containsExactly(LEAVE, RESUME, SCREEN_OFF).inOrder();
        corners.close();
        assertThat(sent).hasSize(3);
        sent.clear();
        opened(GeometrySession.Kind.ROTATION).close();
        assertThat(sent).containsExactly(SCREEN_OFF, RESUME, LEAVE).inOrder();
    }

    @Test
    void whatWasNotOpenedIsNotClosed() throws Exception {
        keystoneAfterAMove = false;
        GeometrySession s = new GeometrySession(vendor, GeometrySession.Kind.KEYSTONE);
        s.key();
        s.close();
        assertThat(sent).isEmpty();
        s.open();
        s.close();
        assertWithMessage("no key, and the keystone after a move was off").that(sent).containsExactly(SCREEN_ON, SCREEN_OFF).inOrder();
    }

    /** Else the vendor would keep its light down, or its keystone off, because of another call. */
    @Test
    void aCallThatGotLostDoesNotKeepTheOthersBack() throws Exception {
        for (GeometrySession.Kind kind : GeometrySession.Kind.values()) {
            for (String one : new String[] {LEAVE, RESUME, SCREEN_OFF}) {
                sent.clear();
                GeometrySession s = opened(kind);
                lost.add(one);
                assertThrows(IOException.class, s::close, kind + " " + one);
                assertWithMessage(kind + " " + one).that(sent).containsExactly(LEAVE, RESUME, SCREEN_OFF);
                lost.clear();
                aNewProcess();
            }
        }
    }

    private static List<String> owed() {
        List<String> out = new ArrayList<>(List.of(GeometryOwed.prepare(0), GeometryOwed.MOVE_AK, GeometryOwed.SCREEN));
        out.removeIf(key -> !GeometryOwed.owed(key));
        return out;
    }

    /** Each call that opens something is written down until its close went out, so a process that dies in between leaves nothing open. */
    @Test
    void whatIsOpenIsOwedUntilItsCloseWentOut() throws Exception {
        String[] closes = {LEAVE, RESUME, SCREEN_OFF}, keys = {GeometryOwed.prepare(0), GeometryOwed.MOVE_AK, GeometryOwed.SCREEN};
        for (GeometrySession.Kind kind : GeometrySession.Kind.values()) {
            GeometrySession s = opened(kind);
            assertThat(owed()).containsExactlyElementsIn(keys);
            s.close();
            assertThat(owed()).isEmpty();
            for (int i = 0; i < closes.length; i++) {
                sent.clear();
                GeometrySession t = opened(kind);
                lost.add(closes[i]);
                assertThrows(IOException.class, t::close);
                assertWithMessage(kind + " " + closes[i]).that(owed()).containsExactly(keys[i]);
                lost.clear();
                aNewProcess();
            }
            sent.clear();
        }
    }

    /** What the disk does not know of nobody would close after a crash. */
    @Test
    void whatCannotBeWrittenDownIsNotOpened() throws Exception {
        Set<String> refused = new HashSet<>(Set.of(GeometryOwed.SCREEN, GeometryOwed.prepare(0), GeometryOwed.MOVE_AK));
        OwedCalls.Memory disk = new OwedCalls.Memory();
        GeometryOwed.install(new OwedCalls(new OwedCalls.Store() {
            @Override public boolean get(String key) { return disk.get(key); }

            @Override public boolean put(String key, boolean on) { return !(on && refused.contains(key)) && disk.put(key, on); }
        }, (key, e) -> { }));
        GeometrySession s = new GeometrySession(vendor, GeometrySession.Kind.KEYSTONE);
        assertThrows(OwedCalls.NotKept.class, s::open);
        s.key();
        s.close();
        assertThat(sent).isEmpty();
        refused.remove(GeometryOwed.SCREEN);
        s.open();
        assertWithMessage("the keystone after a move goes on").that(sent).containsExactly(SCREEN_ON);
        assertThrows(OwedCalls.NotKept.class, s::key);
        refused.clear();
        s.key();
        s.close();
        assertThat(sent).containsExactly(SCREEN_ON, ENTER, LEAVE, SCREEN_OFF).inOrder();
    }

    /** While the level angles pause it the vendor says that the keystone after a move is off. The page needs the pause until it closes. */
    @Test
    void aPageTakesOverThePauseOfTheLevelAngles() throws Exception {
        keystoneAfterAMove = false;
        GeometryOwed.pauseMoveAk(GeometryOwed.ANGLES_AK);
        GeometrySession s = new GeometrySession(vendor, GeometrySession.Kind.KEYSTONE);
        s.open();
        assertThat(sent).containsExactly(SCREEN_ON, PAUSE).inOrder();
        GeometryOwed.resumeMoveAk(GeometryOwed.ANGLES_AK, () -> sent.add("too early"));
        sent.clear();
        s.close();
        assertThat(sent).containsExactly(RESUME, SCREEN_OFF).inOrder();
        assertThat(GeometryOwed.moveAkPaused()).isFalse();
    }

    /** At its top speed the vendor bypasses its picture engine, and a keystone would do nothing or break the picture. */
    @Test
    void theTopSpeedOfAGameHasNoKeystone() throws Exception {
        for (int option = 0; option <= 4; option++) {
            boolean top = option == 2 || option == 3;
            speed = option;
            for (int mode : new int[] {9, GeometryLimit.PICTURE_GAME}) {
                picture = mode;
                for (int[] state : new int[][] {{RUNS, 0, option}, {IDLE, 0, option}, null}) {
                    game = state;
                    boolean plays = mode == GeometryLimit.PICTURE_GAME || state != null && state[0] == RUNS;
                    assertWithMessage(option + " " + mode + " " + Arrays.toString(state)).that(GeometrySession.gameFast(vendor)).isEqualTo(top && plays);
                }
            }
        }
    }
}
