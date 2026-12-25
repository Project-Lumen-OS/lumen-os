// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

/** What the projector knows about a plug in its 3.5 mm jack (menu.json sound.output "jack", and whether the unit has one). */
public enum Jack {
    /** The kernel reports the plug: the output is listed while something is plugged in, and Auto may take it. */
    SENSED,
    /** The kernel reports nothing (Z9X HB): the output is always listed, the user picks it by hand, Auto never takes it. */
    MANUAL,
    /** The projector has no such jack. An output that the kernel reports all the same (Play 6) is not taken. */
    NONE
}
