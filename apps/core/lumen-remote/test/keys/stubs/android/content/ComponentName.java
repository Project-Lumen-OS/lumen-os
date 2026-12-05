// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

public final class ComponentName {
    private final String pkg, cls;

    public ComponentName(Context c, Class<?> k) { pkg = c.getPackageName(); cls = k.getName(); }

    public ComponentName(String pkg, String cls) { this.pkg = pkg; this.cls = cls; }

    public String getPackageName() { return pkg; }

    public String getClassName() { return cls; }

    public String flattenToString() { return pkg + "/" + cls; }
}
