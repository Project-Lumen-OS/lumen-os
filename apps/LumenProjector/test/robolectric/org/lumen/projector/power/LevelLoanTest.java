// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.RemoteException;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.Disk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The light level that a page of the Play 6 borrows: the user gets his own back, and only his own. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class LevelLoanTest {
    /** The projector's light, which records what is asked of it. */
    private static class Light implements LampLevel {
        final List<String> calls = new ArrayList<>();
        int level, cap = 10;
        boolean dead;

        Light(int level) { this.level = level; }

        @Override public int get() throws RemoteException {
            if (dead) throw new RemoteException("dead");
            calls.add("get");
            return level;
        }

        @Override public void set(int l) throws RemoteException {
            if (dead) throw new RemoteException("dead");
            calls.add("set " + l);
            level = Math.min(l, cap);
        }
    }

    private final SharedPreferences page = RuntimeEnvironment.getApplication().getSharedPreferences("p6_lens", Context.MODE_PRIVATE);
    private final LevelLoan loan = new LevelLoan("Test");

    private void mark(int m) { page.edit().putInt("restore", m).commit(); }

    @Test
    public void aDimmedLightComesBack() {
        Light g = new Light(8);
        loan.dim(page, g, 3);
        assertThat(g.calls).containsExactly("get", "set 3", "get").inOrder();
        assertThat(LevelLoan.owed(page)).isTrue();
        assertWithMessage("the stored mark, as every version wrote it").that(page.getInt("restore", 0)).isEqualTo(803);
        g.calls.clear();
        loan.giveBack(page, g, "off");
        assertThat(g.calls).containsExactly("get", "set 8", "get").inOrder();
        assertThat(LevelLoan.owed(page)).isFalse();
    }

    @Test
    public void theLightIsNeverMadeBrighterByADim() {
        for (int want : new int[] {5, 9}) {
            Light g = new Light(5);
            loan.dim(page, g, want);
            assertThat(g.calls).containsExactly("get");
            assertThat(LevelLoan.owed(page)).isFalse();
        }
    }

    @Test
    public void aLevelThatSomebodyChangedMeanwhileStays() {
        Light g = new Light(8);
        loan.dim(page, g, 3);
        g.level = 6;
        g.calls.clear();
        loan.giveBack(page, g, "off");
        assertThat(g.calls).containsExactly("get");
        assertThat(g.level).isEqualTo(6);
        assertThat(LevelLoan.owed(page)).isFalse();
    }

    /** A dead process left its level: the next one gives the user's back, and a page that opens before that still knows it. */
    @Test
    public void aMarkOfADeadProcessIsHonoured() {
        mark(903);
        Light g = new Light(3);
        loan.dim(page, g, 2);
        assertThat(page.getInt("restore", 0)).isEqualTo(902);
        loan.giveBack(page, g, "connect");
        assertThat(g.level).isEqualTo(9);
        mark(904);
        g = new Light(4);
        new LevelLoan("Test").giveBack(page, g, "connect");
        assertThat(g.level).isEqualTo(9);
    }

    /** The mark is of another time when the projector reads another level: that level is the user's now. */
    @Test
    public void anOldMarkIsNotTheUsersLevel() {
        mark(903);
        Light g = new Light(7);
        loan.dim(page, g, 2);
        loan.giveBack(page, g, "off");
        assertThat(g.level).isEqualTo(7);
    }

    @Test
    public void theKeysOfTheLensModeStepFromTheUsersLevelAndGiveItBack() throws Exception {
        Light g = new Light(5);
        loan.begin();
        assertThat(loan.step(page, g, 1)).isEqualTo(6);
        assertThat(loan.step(page, g, 1)).isEqualTo(7);
        assertWithMessage("read once, then only read back").that(g.calls).containsExactly("get", "set 6", "get", "set 7", "get").inOrder();
        assertThat(page.getInt("restore", 0)).isEqualTo(507);
        loan.giveBack(page, g, "off");
        assertThat(g.level).isEqualTo(5);
    }

    @Test
    public void atTheEndsNothingIsWritten() throws Exception {
        Light g = new Light(10);
        loan.begin();
        assertThat(loan.step(page, g, 1)).isEqualTo(10);
        assertThat(g.calls).containsExactly("get");
        assertThat(LevelLoan.owed(page)).isFalse();
    }

    /** On battery the vendor takes less than was asked: the level it took is the one that is ours. */
    @Test
    public void aCappedLevelIsStillGivenBack() throws Exception {
        Light g = new Light(4);
        g.cap = 5;
        loan.begin();
        loan.step(page, g, 1);
        assertThat(loan.step(page, g, 1)).isEqualTo(5);
        assertThat(page.getInt("restore", 0)).isEqualTo(405);
        loan.giveBack(page, g, "off");
        assertThat(g.level).isEqualTo(4);
    }

    @Test
    public void aNewSessionReadsTheLevelAgain() throws Exception {
        Light g = new Light(5);
        loan.begin();
        loan.step(page, g, 1);
        loan.giveBack(page, g, "off");
        g.level = 2;
        loan.begin();
        assertThat(loan.step(page, g, 1)).isEqualTo(3);
    }

    @Test
    public void anUnreadableLevelMovesNothing() throws Exception {
        Light g = new Light(0);
        loan.begin();
        assertThat(loan.step(page, g, 1)).isEqualTo(0);
        loan.dim(page, g, 1);
        assertThat(g.calls).containsExactly("get", "get");
    }

    /** Nobody would give the level back after a crash, so it is not borrowed. */
    @Test
    public void withoutItsMarkTheLightStaysAsItIs() throws Exception {
        Disk disk = new Disk(RuntimeEnvironment.getApplication());
        SharedPreferences page = disk.getSharedPreferences("p6_lens", Context.MODE_PRIVATE);
        Light g = new Light(8);
        disk.full(true);
        loan.dim(page, g, 3);
        loan.begin();
        assertThat(loan.step(page, g, -1)).isEqualTo(8);
        assertThat(g.calls).containsExactly("get", "get").inOrder();
        assertThat(LevelLoan.owed(page)).isFalse();
        disk.full(false);
        assertThat(loan.step(page, g, -1)).isEqualTo(7);
        disk.full(true);
        assertThat(loan.step(page, g, -1)).isEqualTo(7);
        disk.powerCut();
        loan.giveBack(page, g, "connect");
        assertWithMessage("the mark of the step that went out").that(g.level).isEqualTo(8);
    }

    /** The vendor took less than was asked, and that is not on the disk: a level that nobody knows as ours may not stay. */
    @Test
    public void aCappedLevelWithoutAMarkGoesBackAtOnce() throws Exception {
        Disk disk = new Disk(RuntimeEnvironment.getApplication());
        SharedPreferences page = disk.getSharedPreferences("p6_lens", Context.MODE_PRIVATE);
        Light g = new Light(4) {
            @Override public void set(int l) throws RemoteException {
                super.set(l);
                disk.full(true);
            }
        };
        g.cap = 5;
        loan.begin();
        loan.step(page, g, 1);
        assertThat(g.level).isEqualTo(5);
        disk.full(false);
        g.cap = 4;
        assertThat(loan.step(page, g, 1)).isEqualTo(4);
        assertThat(g.level).isEqualTo(4);
        assertThat(LevelLoan.owed(page)).isFalse();
    }

    @Test
    public void aDeadVendorKeepsTheMarkForTheNextConnection() {
        Light g = new Light(8);
        loan.dim(page, g, 3);
        g.dead = true;
        loan.giveBack(page, g, "off");
        assertThat(LevelLoan.owed(page)).isTrue();
        g.dead = false;
        loan.giveBack(page, g, "connect");
        assertThat(g.level).isEqualTo(8);
    }
}
