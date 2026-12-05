// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content.res;

public class Resources {
    private final Configuration config;

    public Resources(Configuration config) { this.config = config; }

    public Configuration getConfiguration() { return config; }
}
