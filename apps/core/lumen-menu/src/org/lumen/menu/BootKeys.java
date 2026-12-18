// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * The remote power key while the projector is still starting, one rule for every press machine (core power PowerKey and
 * Play6PowerKey, the X50 family's PowerPress through X50Power). Stock (G0148 services.jar PhoneWindowManager
 * interceptKeyBeforeQueueing): no key acts before the system is booted, and every key is dropped while the boot
 * animation runs ("bootanim is running, ignore key"), so a start never ends in the power menu, a sleep or a power off.
 * Lumen holds the key until Android has finished the start: {@link #BOOT_COMPLETED} 1 AND the user unlocked. Android sets
 * {@code sys.boot_completed} in ActivityManagerService.finishBooting right after boot phase 1000, while the user unlock
 * and "Posting BOOT_COMPLETED" (UserController) follow 1 to 2 s later: the press that opened the power menu on testers'
 * HBs came exactly in that gap (a user report; a user report at every start of the report, the BT remote's power press delivered
 * right after the remote reconnected), and the menu's 15 s count then powered the projector off by itself. A press that
 * went down during the start does nothing, held or not; the next press acts. Plain Java: the callers read the two
 * system properties and UserManager.isUserUnlocked.
 */
public final class BootKeys {
    /** Android's start complete property ("1" from ActivityManagerService.finishBooting on). */
    public static final String BOOT_COMPLETED = "sys.boot_completed";
    /** The init state of the boot animation service ("running" while it shows). */
    public static final String BOOTANIM = "init.svc.bootanim";

    private BootKeys() {}

    /**
     * Null when a power press that goes down now may act, else why it does nothing. userUnlocked: the user is unlocked
     * (UserManager.isUserUnlocked; Android posts BOOT_COMPLETED right after it).
     */
    public static String refuse(String bootCompleted, String bootanim, boolean userUnlocked) {
        if ("running".equals(bootanim)) return "boot animation running";
        if (!"1".equals(bootCompleted)) return "start not complete";
        if (!userUnlocked) return "start not complete (user not unlocked)";
        return null;
    }
}
