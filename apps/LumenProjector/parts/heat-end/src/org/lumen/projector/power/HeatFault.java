// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

/** Why a projector turns itself off. */
public enum HeatFault {
    HOT,
    /** Nobody knows how hot it is. */
    UNREAD,
    /** A fan stands still, or the fans do not say whether they turn. */
    FAN
}
