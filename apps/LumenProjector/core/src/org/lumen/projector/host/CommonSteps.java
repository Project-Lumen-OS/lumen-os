// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.host;

import android.content.Context;

import org.lumen.control.android.PhoneRemote;
import org.lumen.core.android.LumenCore;
import org.lumen.projector.panel.ProjectorMenu;

/** The steps that families share. Where one stands in the start is the family's order. */
public final class CommonSteps {
    private CommonSteps() {}

    /** The rows of the professional settings page as actions of the remote's keys. */
    public static ModuleStep menuKeys(Context app) { return ModuleStep.of("ProKeys", () -> ProjectorMenu.installKeys(app)); }

    /** The remote in the stock XGIMI phone app: it finds the projector on the network, connects and sends its commands. */
    public static ModuleStep phoneRemote(Context app) { return ModuleStep.of("PhoneRemote.start", () -> PhoneRemote.start(app)); }

    /** Lumen Core, the door of the Lumen Store modules: the values and the pages of the same menu. */
    public static ModuleStep lumenCore(Context app) {
        return ModuleStep.of("LumenCore.start", () -> LumenCore.start(app, () -> ProjectorMenu.remote(app), ProjectorMenu::built));
    }
}
