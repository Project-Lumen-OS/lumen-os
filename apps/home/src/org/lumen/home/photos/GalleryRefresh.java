// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import org.lumen.download.ParallelDownload;

/**
 * One refresh of the Gallery screensaver's photos (the daily job, {@link GalleryJob}): at most once a day, and only
 * while fewer than {@link #KEEP} are kept or the last refresh is a day old. A first fill takes {@link #KEEP} photos, a
 * daily one {@link #DAILY} new ones and then lets the oldest go, so about {@link #KEEP} stay for the screensaver to
 * show offline. Unsplash first when the build has its access ({@link GalleryConfig}); when it has none, may not be asked
 * ("No contact" over an address of Lumen), refuses (a wrong key, its hourly limit) or answers nothing new, Wikimedia Commons. A photo
 * that fails is left out, the others go on. Each kept Unsplash photo counts one download there. Plain Java over {@link Http} (host test GalleryTest).
 */
final class GalleryRefresh {
    /** Photos kept for the screensaver, and the new ones of a daily refresh. */
    static final int KEEP = 100, DAILY = 20;
    /** API calls of one refresh at most: Unsplash (a first fill: 100 photos in four of its 30, its hourly limit counts
     *  every call), Commons (a page of 50 files keeps about ten: only free JPEG landscapes by a named author). */
    static final int CALLS = 4, COMMONS_CALLS = 8;
    /** A refresh is due this long after the last one that kept photos (a daily job that runs a little early too). */
    static final long DUE_MS = 20 * 3600_000L;

    enum Result { FRESH, DONE, NETWORK, FAILED }

    /** When the last refresh that kept photos ran (0 never). */
    interface Memory {
        long lastDone();

        void done(long when);
    }

    private final Http http;
    private final GalleryConfig cfg;
    private final PhotoStore store;
    private final Memory mem;
    private final LongSupplier clock;
    private final Random rnd;
    private final int scrW, scrH;
    private final String lang;
    private int saved, tracked;
    private String source = "";

    GalleryRefresh(Http http, GalleryConfig cfg, PhotoStore store, Memory mem, LongSupplier clock, Random rnd,
                   int scrW, int scrH, String lang) {
        this.http = http;
        this.cfg = cfg;
        this.store = store;
        this.mem = mem;
        this.clock = clock;
        this.rnd = rnd;
        this.scrW = scrW;
        this.scrH = scrH;
        this.lang = lang;
    }

    int saved() {
        return saved;
    }

    int tracked() {
        return tracked;
    }

    /** The source the photos of this run came from ("" before any). */
    String source() {
        return source;
    }

    Result run(BooleanSupplier stop) {
        long now = clock.getAsLong(), last = mem.lastDone();
        int have = store.count();
        if (have >= KEEP && last <= now && now - last < DUE_MS) return Result.FRESH;
        int want = have < KEEP ? KEEP - have : DAILY;
        try {
            List<GalleryArt> found = cfg.unsplash() ? unsplash(want, stop) : new ArrayList<>();
            source = Unsplash.SOURCE;
            if (found.isEmpty()) {
                found = commons(want, stop);
                source = Commons.SOURCE;
            }
            if (found.isEmpty()) return Result.FAILED;
            int failed = 0;
            for (GalleryArt a : found) {
                if (saved >= want || stop.getAsBoolean()) break;
                try (InputStream in = http.open(a.url)) {
                    if (store.save(a.source, a.id, now, a.place, a.author, a.licence, in) == null) continue;
                } catch (IOException e) {
                    failed++;
                    continue;
                }
                saved++;
                track(a);
            }
            int over = store.count() - KEEP;
            if (over > 0) store.dropOldest(over);
            if (saved > 0) {
                mem.done(now);
                return Result.DONE;
            }
            return failed > 0 ? Result.NETWORK : Result.FAILED;
        } catch (IOException e) {
            return Result.NETWORK;
        }
    }

    /** Unsplash's random photos not kept yet; empty when Unsplash refuses (then Commons is asked). */
    private List<GalleryArt> unsplash(int want, BooleanSupplier stop) throws IOException {
        List<GalleryArt> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int call = 0; call < CALLS && out.size() < want && !stop.getAsBoolean(); call++) {
            Http.Reply r;
            try {
                r = http.get(Unsplash.randomUrl(cfg.api, cfg.topics, want - out.size()), Unsplash.headers(cfg.key));
            } catch (ParallelDownload.Refused e) {           // a Lumen server, and the user wants no contact with one
                break;
            }
            if (!r.ok()) break;                              // 401 a wrong key, 403 the hourly limit: what came so far
            int before = out.size();
            for (GalleryArt a : Unsplash.parse(r.body, scrW, scrH, cfg.api)) {
                if (seen.add(a.id) && !store.has(a.source, a.id)) out.add(a);
            }
            if (out.size() == before) break;                 // nothing new: asking again would not help
        }
        return out;
    }

    /** Commons' featured landscapes not kept yet, from random stretches of the categories, shuffled. */
    private List<GalleryArt> commons(int want, BooleanSupplier stop) throws IOException {
        List<GalleryArt> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int call = 0; call < COMMONS_CALLS && out.size() < want && !stop.getAsBoolean(); call++) {
            String cat = Commons.CATEGORIES[rnd.nextInt(Commons.CATEGORIES.length)];
            Http.Reply r = http.get(Commons.listUrl(cat, Commons.start(rnd, clock.getAsLong()), lang));
            if (!r.ok()) break;
            List<GalleryArt> page = Commons.parse(r.body);
            Collections.shuffle(page, rnd);
            for (GalleryArt a : page) if (seen.add(a.id) && !store.has(a.source, a.id)) out.add(a);
        }
        return out;
    }

    /** Unsplash's download count of a kept photo; best effort (a failed count never drops the photo). */
    private void track(GalleryArt a) {
        if (a.track == null) return;
        try {
            if (http.get(a.track, Unsplash.headers(cfg.key)).ok()) tracked++;
        } catch (IOException e) {
            // a count that is lost
        }
    }
}
