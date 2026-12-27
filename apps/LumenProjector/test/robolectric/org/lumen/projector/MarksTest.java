// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Nothing is taken without its mark on the disk, and a mark of something that nobody took is on no disk and in no memory. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class MarksTest {
    private final Disk disk = new Disk(RuntimeEnvironment.getApplication());
    private final SharedPreferences file = disk.getSharedPreferences("marks", Context.MODE_PRIVATE);
    private final List<Boolean> heard = new ArrayList<>();

    @Before public void whatStandsThere() { file.edit().putInt("level", 803).putString("name", "of before").putBoolean("other", true).commit(); }

    private boolean keep(int level) { return Marks.keep(file, e -> e.putInt("level", level).putString("name", "new").putLong("time", 5), "level", "name", "time"); }

    private void isAsBefore() {
        assertThat(file.getInt("level", 0)).isEqualTo(803);
        assertThat(file.getString("name", "")).isEqualTo("of before");
        assertThat(file.contains("time")).isFalse();
        assertThat(file.getBoolean("other", false)).isTrue();
    }

    @Test public void aMarkThatIsKeptOutlivesAPowerCut() {
        assertThat(keep(902)).isTrue();
        disk.powerCut();
        assertThat(file.getInt("level", 0)).isEqualTo(902);
        assertThat(file.getLong("time", 0)).isEqualTo(5);
    }

    /** As Android keeps a refused write in its memory, the next write of anything would bring the mark to the disk. */
    @Test public void aMarkThatIsRefusedLeavesNothingBehind() {
        disk.full(true);
        assertThat(keep(902)).isFalse();
        isAsBefore();
        disk.full(false);
        file.edit().putBoolean("other", true).commit();
        disk.powerCut();
        isAsBefore();
    }

    @Test public void aMarkThatCannotEvenBeMadeIsNotKept() {
        assertThat(Marks.keep(file, e -> { throw new IllegalStateException("no"); }, "level")).isFalse();
        isAsBefore();
    }

    @Test public void theMainThreadHearsItLater() {
        Marks.keepThen(file, e -> e.putInt("level", 902), heard::add, "level");
        assertThat(heard).isEmpty();
        AppProcess.settle();
        assertThat(heard).containsExactly(true);
        disk.full(true);
        Marks.keepThen(file, e -> e.putInt("level", 701), heard::add, "level");
        AppProcess.settle();
        assertThat(heard).containsExactly(true, false).inOrder();
        assertThat(file.getInt("level", 0)).isEqualTo(902);
    }

    @Test public void whoeverIsInAHurryHearsItToo() {
        assertThat(Marks.keepSoon(file, e -> e.putInt("level", 902), "level")).isTrue();
        disk.powerCut();
        assertThat(file.getInt("level", 0)).isEqualTo(902);
        disk.full(true);
        assertThat(Marks.keepSoon(file, e -> e.putInt("level", 701), "level")).isFalse();
        assertThat(file.getInt("level", 0)).isEqualTo(902);
    }

    /** Nothing was taken for it, so nothing is owed when it comes at last. */
    @Test public void aMarkThatIsLateIsTakenBack() {
        disk.late();
        assertThat(Marks.keepSoon(file, e -> e.putInt("level", 902).putLong("time", 5), "level", "time")).isFalse();
        AppProcess.settle();
        isAsBefore();
        disk.powerCut();
        isAsBefore();
    }

    @Test public void aDiskThatTakesNoWorkKeepsNothing() {
        assertThat(Marks.within(r -> false, () -> true, () -> { })).isFalse();
    }

    /** One that stays would give back once more, over what the user has chosen since. */
    @Test public void aMarkThatTheDiskDoesNotLetGoIsWrittenAgain() {
        disk.full(true);
        Marks.paid(file, e -> e.remove("level"));
        assertThat(file.contains("level")).isFalse();
        AppProcess.run(5 * Marks.AGAIN_MS, 1_000);
        disk.full(false);
        AppProcess.run(Marks.AGAIN_MS, 1_000);
        disk.powerCut();
        assertThat(file.contains("level")).isFalse();
    }
}
