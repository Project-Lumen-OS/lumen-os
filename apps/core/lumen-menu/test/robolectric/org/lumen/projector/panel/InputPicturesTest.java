// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.InputCopy;
import org.lumen.testkit.PrefsDisk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** Where the copies of the picture settings lie: what is said to be kept is there after a power cut, and what is not is said to be not. */
@RunWith(RobolectricTestRunner.class)
public final class InputPicturesTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final InputCopy.Store store = InputPictures.store(app);

    private boolean save(String text) throws Exception {
        Boolean[] kept = new Boolean[1];
        Thread[] on = new Thread[1];
        store.save(text, k -> {
            kept[0] = k;
            on[0] = Thread.currentThread();
        });
        while (kept[0] == null) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(1);
        }
        assertThat(on[0]).isSameInstanceAs(Looper.getMainLooper().getThread());
        return kept[0];
    }

    @Test public void whatIsKeptOutlivesAPowerCut() throws Exception {
        assertThat(InputPictures.stored(app)).isFalse();
        assertThat(save("one")).isTrue();
        PrefsDisk.powerCut();
        assertThat(InputPictures.store(app).load()).isEqualTo("one");
        assertThat(InputPictures.stored(app)).isTrue();
        assertThat(save("")).isTrue();
        PrefsDisk.powerCut();
        assertThat(InputPictures.stored(app)).isFalse();
    }

    @Test public void aDiskThatRefusesIsNoSuccess() throws Exception {
        assertThat(save("one")).isTrue();
        PrefsDisk disk = new PrefsDisk(app).refuses();
        assertThat(save("two")).isFalse();
        disk.accepts();
        PrefsDisk.powerCut();
        assertThat(InputPictures.store(app).load()).isEqualTo("one");
    }

    /** Before the first unlock Android refuses to open them: that is no empty store. */
    @Test public void whatCannotBeOpenedIsNotEmpty() {
        ContextWrapper locked = new ContextWrapper(app) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { throw new IllegalStateException("not until the user is unlocked"); }
        };
        assertThat(InputPictures.store(locked).load()).isNull();
        assertThat(InputPictures.stored(locked)).isFalse();
    }
}
