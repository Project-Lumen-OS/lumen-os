// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.projector.geometry.LensMemory;

/** The projector behind the page of the stored lens positions ({@link LensMemoryActivity}), as its adapter gives it. */
public interface LensMemoryHost {
    /** Main thread: this model has the list, its firmware the calls, and nothing is over the picture or has the motors. The adapter tells the user why not. */
    boolean mayOpen(Context c);

    /** The list of this projector with Lumen's own copies, the same one for the page and for whoever has no screen. */
    LensMemory memory();

    /** A step of the page on the vendor's thread, in the order of the calls. A move takes some seconds there. */
    void run(Runnable step);
}
