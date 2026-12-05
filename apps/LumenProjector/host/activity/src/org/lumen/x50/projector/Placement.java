// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The radios of the stock X50 projection page in the order of the settings tree (k0.json projection_settings:
 * autoVerticalTurn_v5 "auto_turn", dress, hoist, then the rear switch, which stays its own row here). No
 * feature.xml key hides the Auto radio on the X50: the tree lists it and newsettings has no gate for it.
 */
enum Placement { AUTO, DESK, CEILING }
