// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

enum NuiKind {
    /** sys.lumen.nui=ok and nativeui running: eye follow is drawn */
    OK,
    /**
     * sys.lumen.nui_fifo=ready: the image answers the vendor with the native-UI fifo stub and this app draws the eye card itself
     * (every RS30, 2026-12-07, as the Z9X and HB): no stock drawer is needed, the vendor's detector has no follow
     */
    CARD,
    /** before sys.boot_completed: not decided yet (nothing is done) */
    PENDING,
    /** the user's drawer files are not there */
    MISSING,
    /** a drawer file or the blobs partition failed its check */
    BAD,
    /** lumen_blobs.sh could not bind the files (target:, noplaceholder:, option:, mount:, any unknown value) */
    SETUP,
    /** the drawer ran and exited (init.svc.nativeui=stopped, sys.lumen.nui=down) */
    DOWN,
    /** sys.lumen.nui=ok after boot, but the service is not running */
    NOT_RUNNING,
    /** no sys.lumen.nui at all after boot (lumen_blobs.sh did not run) */
    UNKNOWN
}
