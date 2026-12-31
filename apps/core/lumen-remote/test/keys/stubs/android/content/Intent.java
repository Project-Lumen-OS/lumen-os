// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Host stub: the fields the keys package sets, kept so tests can read what was started. */
public class Intent {
    public static final String ACTION_MAIN = "android.intent.action.MAIN";
    public static final String ACTION_ALL_APPS = "android.intent.action.ALL_APPS";
    public static final String CATEGORY_LEANBACK_LAUNCHER = "android.intent.category.LEANBACK_LAUNCHER";
    public static final String CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER";
    public static final String CATEGORY_HOME = "android.intent.category.HOME";
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000;
    public static final int FLAG_ACTIVITY_CLEAR_TOP = 0x04000000;
    public static final int FLAG_ACTIVITY_RESET_TASK_IF_NEEDED = 0x00200000;

    public String action;
    public String pkg;
    public String cls;
    public int flags;
    public final Set<String> categories = new LinkedHashSet<>();
    public final Map<String, Integer> ints = new HashMap<>();
    public final Map<String, String> strings = new HashMap<>();

    public Intent() {}

    public Intent(String action) { this.action = action; }

    public Intent(Context c, Class<?> k) { pkg = c.getPackageName(); cls = k.getName(); }

    public Intent addCategory(String c) { categories.add(c); return this; }

    public Intent setPackage(String p) { pkg = p; return this; }

    public Intent setClassName(String p, String c) { pkg = p; cls = c; return this; }

    public ComponentName getComponent() { return cls == null ? null : new ComponentName(pkg, cls); }

    public Intent addFlags(int f) { flags |= f; return this; }

    public Intent putExtra(String k, int v) { ints.put(k, v); return this; }
    public Intent putExtra(String k, boolean v) { ints.put(k, v ? 1 : 0); return this; }
    public Intent putExtra(String k, String v) { strings.put(k, v); return this; }

    public int getIntExtra(String k, int def) { return ints.getOrDefault(k, def); }

    public String getStringExtra(String k) { return strings.get(k); }

    public String getAction() { return action; }
}
