// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

/** Something is not as it has to be. Nothing goes on before a person has looked at it, and the message is for this person. */
open class Refused(message: String) : Exception(message)

/** Nothing is wrong, but somebody has to do something first. */
open class Waits(message: String) : Exception(message)

inline fun need(good: Boolean, why: () -> String) {
    if (!good) throw Refused(why())
}
