// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

public enum RevisionVerdict {
    /** check, dry run and the real install */
    LIVE,
    /** check and dry run only; a real install is refused (no switch opens it) */
    DRY,
    /** the check itself fails: no plan id, no dry run */
    REFUSE
}
