// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.geometry.OwedCalls;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * An optional part of this app: what some projectors of the family have and others do not. Its classes, texts, vendor calls and manifest entries
 * are one feature of the recipe (activity.features, mt9681-aidl.features), and the class {@code Parts} of the model's family names the parts of its app.
 * The shared code asks {@link ModelParts}, never a part by its name, so an app without a part has nothing of it.
 */
interface ModelPart {
    /** The rows of the menu that open a screen of this part. */
    default Set<FeatureId> screens() { return Collections.emptySet(); }

    /** Opens one of {@link #screens}; {@code back} brings the menu back, null when it was not opened from the menu. False: it could not. */
    default boolean open(Context app, FeatureId screen, Runnable back) { return false; }

    /** Its section of the menu, null for a part without rows of its own. */
    default X50Rows rows(X50RowsEnv env) { return null; }

    /** Process start, on a projector of the family. */
    default void start(Context app) {}

    default void screenOn() {}

    /** The closes that a dead process of this part can still owe to the vendor (GeometryOwed). */
    default List<OwedCalls.Close> owed() { return Collections.emptyList(); }

    /** Steps of a lens motor without its screen (ProjectorFeatures.LensSteps), null for a motor of another part. The caller's thread. */
    default ProjectorFeatures.Result lensStep(String motor, String dir, int steps) { return null; }

    /** The stored lens positions, null for any other part. */
    default ProjectorFeatures.LensPositions lens(Context app) { return null; }

    /** The user's light level at the narrow stops of the iris, null for any other part. */
    default NarrowLight narrowLight() { return null; }
}
