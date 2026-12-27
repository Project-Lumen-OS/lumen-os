// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static org.lumen.projector.HalController.prop;

import android.os.UserManager;
import android.util.Log;

import org.lumen.projector.Handshake.Call;
import org.lumen.projector.Handshake.Connect;
import org.lumen.projector.Handshake.Wait;
import org.lumen.projector.hal.BootStage;
import org.lumen.projector.hal.GmpfClient;

import java.util.List;

/**
 * The handshake of the Z9X HB (stock analysis, proven on its firmware). It begins before the user unlocks the projector. The numbers are the codes of its
 * services System, Power and ProjectorFocus. The lamp, for which the Z9X waits (vendor.xgimi.ledOn), counts for nothing here.
 */
final class AidlHandshake {
    private static final String EARLY = "boot_id_early", LATE = "boot_id_late";
    /** getBootAnimState: over. */
    private static final int ANIMATION_OVER = 2;

    private AidlHandshake() {}

    static Handshake of(HalController hc) {
        return new Handshake(hc, 500,
                List.of(GmpfClient::connectFocusManager),                                                     // ProjectorFocus 1
                new Connect(120_000),
                new Call("System 32 setBootAnimState(1)", 5, GmpfClient::setBootAnimRunning)
                        .onlyIf(g -> !hc.sentInThisBoot(EARLY) && animationRuns() && g.getBootAnimState() != ANIMATION_OVER),
                new Call("System 36 setSystemUIState(1)", 5, GmpfClient::setSystemUiReady).once(EARLY).tells(() -> hc.bootStates.uiReady = true),
                new Call("Power 2 goToBootCompleted(0)", 5, g -> g.goToBootCompleted(BootStage.EARLY)).once(EARLY),
                new Wait("the end of the boot animation", 200, 180_000, () -> !animationRuns()),
                new Call("System 32 setBootAnimState(2)", 5, GmpfClient::setBootAnimFinished).once(LATE).tells(() -> hc.bootStates.animationOver = true),
                new Wait("the unlock", 500, 300_000, () -> unlocked(hc)),
                new Call("Power 2 goToBootCompleted(1)", 5, g -> g.goToBootCompleted(BootStage.AFTER_BOOTANIM)).once(LATE),
                // the last one that changes something: it starts the autofocus of the vendor (stock HB SystemUI FocusUIV2.start)
                new Call("ProjectorFocus 8 sendFocusStatus(17)", 5, GmpfClient::sendPowerOnUiReady).once("boot_id_17"),
                new Call("System 33 getBootAnimState()", 1, g -> Log.i("LumenHal", "the boot animation is at " + g.getBootAnimState() + " for the vendor")));
    }

    private static boolean animationRuns() { return "running".equals(prop("init.svc.bootanim")); }

    private static boolean unlocked(HalController hc) {
        UserManager users = hc.appContext().getSystemService(UserManager.class);
        return users == null || users.isUserUnlocked();
    }
}
