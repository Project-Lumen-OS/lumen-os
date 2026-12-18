// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;

/** The actual TV input boot-source store, with the old app and Android storage as test doubles. */
public final class BootSourceTest {
    private static int n, bad;

    private static void eq(String what, int want, int got) {
        n++;
        if (want != got) { bad++; System.out.println("FAIL " + what + ": want " + want + ", got " + got); }
    }

    private static final class Store extends Context implements SharedPreferences {
        final Map<String, Object> values = new HashMap<>();
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            if (!"lumen_hdmi".equals(name)) throw new AssertionError("wrong store: " + name);
            return this;
        }
        @Override public boolean contains(String k) { return values.containsKey(k); }
        @Override public boolean getBoolean(String k, boolean d) { return (Boolean) values.getOrDefault(k, d); }
        @Override public int getInt(String k, int d) { return (Integer) values.getOrDefault(k, d); }
        @Override public String getString(String k, String d) { return (String) values.getOrDefault(k, d); }
        @Override public Editor edit() {
            return new Editor() {
                final Map<String, Object> pending = new HashMap<>();
                @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { pending.put(k, v); return this; }
                @Override public Editor putString(String k, String v) { pending.put(k, v); return this; }
                @Override public void apply() { values.putAll(pending); }
            };
        }
    }

    public static void main(String[] args) {
        Store p = new Store();
        p.edit().putInt("boot_source", 0).apply(); // The old watcher persisted its default even without a menu write.
        HdmiInputs.legacy = 1;
        eq("G0082: migrate projector HDMI 1 over the stored default", 1, BootSource.get(p));
        HdmiInputs.legacy = 2;
        HdmiInputs.reads = 0;
        eq("do not import a second time", 1, BootSource.get(p));
        eq("no legacy IPC after migration", 0, HdmiInputs.reads);
        BootSource.set(p, 0);
        eq("a subsequent Home choice stays saved", 0, BootSource.get(p));

        p = new Store();
        HdmiInputs.legacy = 2;
        eq("G0130: migrate projector HDMI 2 into an empty store", 2, BootSource.get(p));
        eq("the migrated value is in the TV input store", 2, p.getInt("boot_source", -1));

        p = new Store();
        p.edit().putInt("boot_source", 1).apply();
        eq("an existing TV input port wins over the projector's old port", 1, BootSource.get(p));
        p = new Store();
        BootSource.set(p, 0);
        eq("an explicit new Home choice wins even before migration", 0, BootSource.get(p));

        Store concurrent = new Store();
        HdmiInputs.duringRead = () -> BootSource.set(concurrent, 0);
        eq("a Home choice during the legacy IPC wins", 0, BootSource.get(concurrent));
        HdmiInputs.duringRead = null;

        p = new Store();
        HdmiInputs.legacy = null;
        eq("no reply uses Home for now", 0, BootSource.get(p));
        HdmiInputs.legacy = 2;
        eq("a temporarily unavailable projector is retried", 2, BootSource.get(p));

        p = new Store();
        HdmiInputs.legacy = 8;
        eq("invalid projector port is ignored", 0, BootSource.get(p));
        p = new Store();
        HdmiInputs.legacy = 0;
        p.edit().putBoolean("open_on_boot", true).putString("last_input_id", "2").apply();
        eq("the earlier TV input checkbox migration is unchanged", 2, BootSource.get(p));
        System.out.println("BootSourceTest: " + (n - bad) + "/" + n + " passed");
        if (bad != 0) System.exit(1);
    }
}
