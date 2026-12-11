// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemProperties;
import android.os.UserManager;

import org.lumen.menu.BootKeys;

/** The BootKeys rule over this unit's live state, read once per power press DOWN by every family's press machine. */
public final class BootPress {
    private BootPress() {}

    /** Null when a power press that goes down now may act, else why it does nothing (BootKeys). */
    public static String refuse(Context c) {
        UserManager um = c.getSystemService(UserManager.class);
        return BootKeys.refuse(SystemProperties.get(BootKeys.BOOT_COMPLETED, ""), SystemProperties.get(BootKeys.BOOTANIM, ""),
                um != null && um.isUserUnlocked());
    }
}
