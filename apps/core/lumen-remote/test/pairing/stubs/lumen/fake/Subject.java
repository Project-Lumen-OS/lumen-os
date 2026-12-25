// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package lumen.fake;
/** The pairing under test by its public entry points. Each scenario has its classes anew, so a scenario knows this type alone. */
public interface Subject {
    /** the persistent app starts it (Application.onCreate / boot) */
    void start();
    /** the user asks to pair a remote (Projector settings row / menu remote row) */
    void pair();
    /** what the first-run setup would read: connected / bonded / mode */
    String state();
}
