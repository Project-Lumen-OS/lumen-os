// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.lumen.menu.MenuJson;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Test walk only (test/ui/build_lens.sh puts it under LensMemoryActivity in place of Gmpf, never in an image): the
 * stock lens memory of XGIMI v1.3.38 (libxgimi NimbleOpt_Process, the same on the X50 and the TITAN) in memory. Its
 * texts are the vendor's: the list as cJSON prints it with count and ids as strings, the status with isAtPosition as
 * one raw byte; six slots, a save past them refused, a delete or a go to an id takes the first slot with it.
 * {@link Preset} sets the stored positions and answers the vendor's state and every call it got (test/ui/lens_ui_test.py).
 */
public final class LensWalkVendor implements LensMemoryHal {
    static final LensWalkVendor ONE = new LensWalkVendor();
    /** the vendor's own slot count, not Lumen's LensMemoryHal.SLOTS: the fake must not follow a change of Lumen */
    private static final int VENDOR_SLOTS = 6;

    private final int[] ids = new int[VENDOR_SLOTS];
    private final String[] names = new String[VENDOR_SLOTS];
    private final boolean[] used = new boolean[VENDOR_SLOTS];
    private final List<String> calls = new ArrayList<>();
    private int count, cur = -1;
    private boolean at;

    /** "id:name;id:name" (empty: nothing stored); every call so far is forgotten. */
    synchronized void preset(String spec) {
        java.util.Arrays.fill(used, false);
        count = 0;
        cur = -1;
        at = false;
        calls.clear();
        if (spec == null || spec.isEmpty()) return;
        for (String p : spec.split(";")) {
            int c = p.indexOf(':');
            ids[count] = Integer.parseInt(p.substring(0, c));
            names[count] = p.substring(c + 1);
            used[count++] = true;
        }
    }

    synchronized String state() {
        return "list=" + list() + " calls=" + String.join(" ", calls);
    }

    private String list() {
        StringBuilder b = new StringBuilder("{\"count\":\"").append(count).append("\",\"memories\":[");
        boolean first = true;
        for (int i = 0; i < VENDOR_SLOTS; i++) {
            if (!used[i]) continue;
            b.append(first ? "" : ",").append("{\"id\":\"").append(ids[i]).append("\",\"name\":\"")
                    .append(names[i].replace("\\", "\\\\").replace("\"", "\\\"")).append("\"}");
            first = false;
        }
        return b.append("]}").toString();
    }

    private int slot(int id) {
        for (int i = 0; i < VENDOR_SLOTS; i++) if (used[i] && ids[i] == id) return i;
        return -1;
    }

    private static String field(String json, String key) {
        Object o = MenuJson.parse(json);
        Object v = o instanceof Map ? ((Map<?, ?>) o).get(key) : null;
        return v instanceof String ? (String) v : null;
    }

    @Override public synchronized String lensList() {
        calls.add("111");
        return list();
    }

    @Override public synchronized String lensStatus() {
        calls.add("121");
        return "{\"curID\":" + cur + ",\"isAtPosition\":" + (char) (at ? 1 : 0) + "}";
    }

    @Override public synchronized boolean lensCreate(int id, String json) {
        calls.add("109(" + id + ")");
        if (count >= VENDOR_SLOTS) return false;                       // "Cannot create new memory, max count 6 reached"
        for (int i = 0; i < VENDOR_SLOTS; i++) {
            if (used[i]) continue;
            ids[i] = id;
            String n = field(json, "name");
            names[i] = n == null ? "" : n;
            used[i] = true;
            count++;
            cur = id;
            at = true;
            return true;
        }
        return false;
    }

    @Override public synchronized boolean lensUpdate(int id, String json) {
        calls.add("108(" + id + "," + field(json, "option") + ")");
        int i = slot(id);
        if (i < 0) return false;
        String n = field(json, "name");
        if (n != null) names[i] = n;
        if (!"rename_only".equals(field(json, "option"))) {
            cur = id;
            at = true;
        }
        return true;
    }

    @Override public synchronized boolean lensDelete(int id) {
        calls.add("110(" + id + ")");
        int i = slot(id);
        if (i < 0) return false;
        used[i] = false;
        count--;
        if (cur == id && slot(id) < 0) at = false;
        return true;
    }

    @Override public synchronized boolean lensApply(int id) {
        calls.add("107(" + id + ")");
        if (slot(id) < 0) return false;
        cur = id;
        at = true;
        return true;
    }

    /** am broadcast --es list "1:Sofa;3:Bed" sets the store; any broadcast answers the state as its result data. */
    public static final class Preset extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (i.hasExtra("list")) ONE.preset(i.getStringExtra("list"));
            setResultData(ONE.state());
        }
    }
}
