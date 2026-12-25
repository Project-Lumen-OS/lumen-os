// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.audio.OutputDevice.ARC;
import static org.lumen.audio.OutputDevice.AUTO;
import static org.lumen.audio.OutputDevice.BT;
import static org.lumen.audio.OutputDevice.OPTICAL;
import static org.lumen.audio.OutputDevice.SPEAKER;
import static org.lumen.audio.OutputDevice.USB;
import static org.lumen.audio.OutputDevice.WIRED;

import org.junit.jupiter.api.Test;

/** When an output choice asks the soundbar for System Audio (SoundbarMode), with the soundbar logs it replays. */
final class SoundbarModeTest {
    @Test
    void theSoundbarIsAskedAlways_autoOnlyWhileSystemAudioIsOff() {
        for (boolean on : new boolean[] {true, false}) {
            assertWithMessage("soundbar, System Audio " + on).that(SoundbarMode.requestOnChoice(ARC, true, true, true, on)).isTrue();
            assertWithMessage("Auto, System Audio " + on).that(SoundbarMode.requestOnChoice(AUTO, true, true, true, on)).isEqualTo(!on);
        }
    }

    @Test
    void neverWithoutCecTheSwitchOrAnAudioSystem() {
        for (boolean on : new boolean[] {true, false}) {
            assertWithMessage("CEC off").that(SoundbarMode.requestOnChoice(ARC, false, true, true, on)).isFalse();
            assertWithMessage("soundbar switch off").that(SoundbarMode.requestOnChoice(ARC, true, false, true, on)).isFalse();
            assertWithMessage("no audio system").that(SoundbarMode.requestOnChoice(ARC, true, true, false, on)).isFalse();
        }
    }

    @Test
    void theProjectorsOwnOutputsLeaveSystemAudioAlone() {
        for (String k : new String[] {SPEAKER, BT, WIRED, USB, OPTICAL}) {
            assertWithMessage(k).that(SoundbarMode.soundbar(k)).isFalse();
            assertWithMessage(k).that(SoundbarMode.requestOnChoice(k, true, true, true, false)).isFalse();
        }
    }

    /**
     * An LG soundbar as the HB and X50 rigs logged it (2026-11-14): it plays ARC only on its TV input, its own Bluetooth key
     * broadcasts System Audio off, a request switches it back.
     */
    private static final class Bar {
        boolean flag = true, onArc = true;
        int asked, arcInits;

        void bluetoothKey() { onArc = flag = false; }

        void choose(String kind) {
            if (!SoundbarMode.requestOnChoice(kind, true, true, true, flag)) return;
            asked++;
            flag = true;
            if (!onArc) arcInits++;
            onArc = true;
        }
    }

    @Test
    void theSoundbarComesBackFromItsBluetoothInput() {
        Bar b = new Bar();
        b.bluetoothKey();
        b.choose(ARC);
        assertWithMessage("HB 18:45, X50 23:17: the flag was off").that(b.onArc).isTrue();
        Bar silent = new Bar();
        silent.onArc = false;
        silent.choose(ARC);
        assertWithMessage("beta14: the flag still on, silent until a reboot before the fix").that(silent.onArc).isTrue();
        Bar auto = new Bar();
        auto.onArc = false;
        auto.choose(AUTO);
        assertWithMessage("Auto leaves a soundbar the user moved to Bluetooth there").that(auto.asked).isEqualTo(0);
    }

    @Test
    void speakerKeepsArcUp() {
        // HB 2026-11-15, Kodi playing: Speaker used to end ARC, and the soundbar chosen later stayed silent under the stream
        Bar b = new Bar();
        for (String k : new String[] {SPEAKER, ARC, SPEAKER, AUTO}) b.choose(k);
        assertWithMessage("no ARC initiation under the stream").that(b.arcInits).isEqualTo(0);
        assertWithMessage("ARC").that(b.onArc).isTrue();
    }
}
