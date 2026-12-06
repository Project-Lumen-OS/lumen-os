// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

/** Host stub: the parsing and printing ScreensaverDreams uses, as android.content.ComponentName. */
public final class ComponentName {
    private final String pkg, cls;

    public ComponentName(String pkg, String cls) {
        this.pkg = pkg;
        this.cls = cls;
    }

    public static ComponentName unflattenFromString(String s) {
        int i = s.indexOf('/');
        if (i < 0 || i + 1 >= s.length()) return null;
        String pkg = s.substring(0, i), cls = s.substring(i + 1);
        if (cls.length() > 0 && cls.charAt(0) == '.') cls = pkg + cls;
        return new ComponentName(pkg, cls);
    }

    public String flattenToString() { return pkg + "/" + cls; }

    public String flattenToShortString() {
        return cls.startsWith(pkg + ".") ? pkg + "/" + cls.substring(pkg.length()) : flattenToString();
    }

    @Override public boolean equals(Object o) {
        return o instanceof ComponentName && ((ComponentName) o).flattenToString().equals(flattenToString());
    }

    @Override public int hashCode() { return flattenToString().hashCode(); }
}
