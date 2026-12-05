// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.graphics;

import java.awt.geom.Path2D;

public class Path {
    final Path2D.Float p = new Path2D.Float();

    public void moveTo(float x, float y) { p.moveTo(x, y); }

    public void lineTo(float x, float y) { p.lineTo(x, y); }
}
