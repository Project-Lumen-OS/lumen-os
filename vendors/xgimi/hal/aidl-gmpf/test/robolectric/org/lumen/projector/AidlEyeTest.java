// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.robolectric.annotation.Config;

/** The eye protection of the Z9X HB. */
@Config(shadows = FakeServices.class)
public final class AidlEyeTest extends EyeEvenings {
    public AidlEyeTest() { super(new AidlFamily(), "g0130"); }

    @Override public String calls() { return "Display (61|62|66|67|99|100|126|127)\\(.*"; }

    @Override public String light() { return "Display 66(1)"; }

    @Override public String off() { return "Display 61(0)"; }

    @Override public String isOn() { return "Display 62"; }
}
