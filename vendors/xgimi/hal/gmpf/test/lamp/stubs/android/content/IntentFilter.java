// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

public class IntentFilter {
    public static final int SYSTEM_HIGH_PRIORITY = 1000;
    public final java.util.ArrayList<String> actions = new java.util.ArrayList<>();
    public IntentFilter(String action) { actions.add(action); }
    public void addAction(String action) { actions.add(action); }
    public void setPriority(int p) {}
}
