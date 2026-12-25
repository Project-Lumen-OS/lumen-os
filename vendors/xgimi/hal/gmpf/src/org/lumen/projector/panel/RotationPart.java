// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.projector.GmpfPart;

/** The picture rotation ({@link GmpfRotateIo}). */
public final class RotationPart implements GmpfPart {
    @Override public FeatureId screen() { return FeatureId.KEYSTONE_ROTATION; }

    @Override public void open(Context app, Runnable back) { GmpfRotateIo.open(app, back); }

    @Override public void start(Context app) { GmpfRotateIo.install(app); }
}
