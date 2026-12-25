// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.provider;
public final class Settings { public static final class Secure {
    public static final String USER_SETUP_COMPLETE = "user_setup_complete", TV_USER_SETUP_COMPLETE = "tv_user_setup_complete";
    public static int getInt(android.content.ContentResolver r, String k, int d) { Integer v = lumen.fake.World.secure.get(k); return v == null ? d : v; } }
    public static final class Global {
    public static int getInt(android.content.ContentResolver r, String k, int d) { Integer v = lumen.fake.World.secure.get(k); return v == null ? d : v; } } }
