// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.net.Uri;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import org.robolectric.Robolectric;

/**
 * The TV provider of Android in the first minute of a start: its process is not there yet, so it never answers, and whoever asks it for anything stands
 * still. {@link #typeOf} says which type an intent has without asking it.
 */
public final class LateTvProvider extends ContentProvider {
    /** The type, or that somebody waits for the provider. */
    private static volatile CompletableFuture<String> answer = new CompletableFuture<>();

    public static void install() { Robolectric.setupContentProvider(LateTvProvider.class, TvContract.AUTHORITY); }

    /** What startActivity finds out first about {@code i}, on a thread that may stand still. Fails when that one asks the provider. */
    public static String typeOf(Context c, Intent i) {
        CompletableFuture<String> found = new CompletableFuture<>();
        answer = found;
        Thread caller = new Thread(() -> {
            try {
                found.complete(i.resolveType(c.getContentResolver()));
            } catch (Throwable t) {
                found.completeExceptionally(t);
            }
        }, "startActivity");
        caller.start();
        try {
            return found.join();
        } finally {
            caller.interrupt();
        }
    }

    private static <T> T never(Uri u) {
        answer.completeExceptionally(new AssertionError("this start waits for the TV provider: " + u));
        try {
            new CountDownLatch(1).await();
        } catch (InterruptedException e) {
            // the test is over
        }
        return null;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return never(u); }
    @Override public Cursor query(Uri u, String[] columns, String s, String[] a, String o) { return never(u); }
    @Override public Uri insert(Uri u, ContentValues v) { return never(u); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { never(u); return 0; }
    @Override public int delete(Uri u, String s, String[] a) { never(u); return 0; }
}
