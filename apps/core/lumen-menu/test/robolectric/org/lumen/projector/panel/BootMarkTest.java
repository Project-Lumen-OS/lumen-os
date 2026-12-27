// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The mark of a light that is off: on the disk, or said to be not. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class BootMarkTest {
    private final Disk disk = new Disk(RuntimeEnvironment.getApplication());
    private final List<Boolean> kept = new ArrayList<>();

    /** The app starts. */
    private BootMark mark() { return new BootMark(disk, "a_light"); }

    private boolean stands(BootMark m) { return m.thisBoot() || m.earlierBoot(); }

    private boolean keep() {
        kept.clear();
        mark().keep(kept::add);
        AppProcess.settle();
        assertThat(kept).hasSize(1);
        return kept.get(0);
    }

    @Test public void itOutlivesAPowerCutUntilItIsCleared() {
        assertThat(stands(mark())).isFalse();
        assertThat(keep()).isTrue();
        disk.powerCut();
        assertThat(stands(mark())).isTrue();
        mark().clear();
        AppProcess.settle();
        disk.powerCut();
        assertThat(stands(mark())).isFalse();
    }

    @Test public void aDiskThatRefusesItLeavesNone() {
        disk.full(true);
        assertThat(keep()).isFalse();
        assertThat(stands(mark())).isFalse();
        disk.full(false);
        assertThat(keep()).isTrue();
    }
}
