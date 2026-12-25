// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;

/** Lumen Core as a Store module reaches it: a provider of an app of the image, with the answers that a test gives it. */
public final class FakeCore extends ContentProvider {
    private static final String AUTHORITY = "org.lumen.core";
    private static final Map<String, Bundle> ANSWERS = new ConcurrentHashMap<>();
    private static final List<String> ASKED = Collections.synchronizedList(new ArrayList<>());

    /** A Core that knows nothing yet. */
    public static void install() {
        ANSWERS.clear();
        ASKED.clear();
        Application app = RuntimeEnvironment.getApplication();
        ProviderInfo i = new ProviderInfo();
        i.name = FakeCore.class.getName();
        i.packageName = "org.lumen.projector";
        i.authority = AUTHORITY;
        i.applicationInfo = new ApplicationInfo();
        i.applicationInfo.packageName = i.packageName;
        i.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_INSTALLED;
        shadowOf(app.getPackageManager()).addOrUpdateProvider(i);
        Robolectric.setupContentProvider(FakeCore.class, AUTHORITY);
    }

    /** What Core answers to {@code op} from now on, with its ok. */
    public static void answers(String op, Bundle answer) {
        answer.putBoolean("ok", true);
        ANSWERS.put(op, answer);
    }

    /** What Core was asked and told: the operation, and its key and value where it has them. */
    public static List<String> asked() {
        synchronized (ASKED) {
            return new ArrayList<>(ASKED);
        }
    }

    @Override public Bundle call(String op, String arg, Bundle args) {
        StringBuilder said = new StringBuilder(op);
        for (String k : new String[] {"id", "key", "value"}) if (args != null && args.containsKey(k)) said.append(' ').append(args.get(k));
        ASKED.add(said.toString());
        Bundle answer = ANSWERS.get(op);
        return answer == null ? new Bundle() : new Bundle(answer);
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

    @Override public String getType(Uri u) { return null; }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }

    @Override public int delete(Uri u, String s, String[] a) { return 0; }

    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
