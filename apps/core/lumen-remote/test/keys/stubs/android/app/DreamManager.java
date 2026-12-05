// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.app;

public class DreamManager {
    public boolean dreaming;
    public int stops;

    public boolean isDreaming() { return dreaming; }

    public void stopDream() { stops++; dreaming = false; }
}
