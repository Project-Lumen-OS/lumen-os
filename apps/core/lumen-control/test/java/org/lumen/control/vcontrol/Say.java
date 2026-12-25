// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.vcontrol;

import static com.google.common.truth.Truth.assertWithMessage;

/** Truth with the words of the case in front, for the many answers that are compared field for field. */
final class Say {
    private Say() {}

    static void eq(String what, Object want, Object got) { assertWithMessage(what).that(got).isEqualTo(want); }

    static void yes(String what, boolean ok) { assertWithMessage(what).that(ok).isTrue(); }
}
