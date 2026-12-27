// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static org.lumen.projector.HalController.prop;

import org.lumen.projector.Handshake.Call;
import org.lumen.projector.Handshake.Connect;
import org.lumen.projector.Handshake.Wait;
import org.lumen.projector.hal.BootStage;
import org.lumen.projector.hal.GmpfClient;

import java.util.List;

/** The handshake of the Z9X and the RS 20 line, in the order of the stock (stock analysis, corrected). The numbers are the codes of IGmpf. */
final class HidlHandshake {
    private HidlHandshake() {}

    static Handshake of(HalController hc) {
        return new Handshake(hc, 1_000,
                List.of(GmpfClient::connectFocusManager, GmpfClient::setFocusListener),                       // 298, then 306 with the same callback object
                new Wait("the end of the boot", 500, Handshake.NO_LIMIT, () -> "1".equals(prop("sys.boot_completed"))),
                // marked, so that a process that starts again within the boot connects at once and stops a move that the dead one left running
                new Wait("the lamp", 500, 30_000, () -> "true".equals(prop("vendor.xgimi.ledOn"))).once("boot_id_hs_started"),
                new Connect(0),
                new Call("391 setSystemUIState(1)", 5, GmpfClient::setSystemUiReady).state(() -> hc.bootStates.uiReady = true),
                new Call("237 goToBootCompleted(0)", 2, g -> g.goToBootCompleted(BootStage.EARLY)).once("boot_id_237_0"),
                new Wait("the end of the boot animation", 100, 180_000, () -> !"running".equals(prop("init.svc.bootanim"))),
                new Call("395 setBootAnimState(2)", 5, GmpfClient::setBootAnimFinished).state(() -> hc.bootStates.animationOver = true),
                new Call("237 goToBootCompleted(1)", 2, g -> g.goToBootCompleted(BootStage.AFTER_BOOTANIM)).once("boot_id_237_1"),
                // the last one: it starts the autofocus of the vendor
                new Call("307 sendFocusStatus(17)", 2, GmpfClient::sendPowerOnUiReady).once("boot_id_307_17"));
    }
}
