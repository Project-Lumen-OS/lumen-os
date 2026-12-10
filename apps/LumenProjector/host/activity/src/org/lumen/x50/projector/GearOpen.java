// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * Which menu a key opens, from the activity in front: NOTHING when it cannot be read (fail closed); COVER = this
 * app's old menu on its eye-protection row while LumenEyeGuard's cover is in front ({@link #rowOver}: the way out of
 * a cover kept up by switched-off protection; the quick menu never opens over the cover); QUICK = the shared quick
 * menu D (lumen-menu MenuController) in its activity host, everywhere else.
 */
enum GearOpen { NOTHING, COVER, QUICK }
