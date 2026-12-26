// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The TV service as a test plays it: it keeps what it is sent, the motion compensation for each picture mode by itself, and every write is a line of
 * {@link #writes}.
 */
public class FakeTv implements TvConfig {
    public final List<String> writes = new ArrayList<>();
    public final List<String> log = new ArrayList<>();
    private final Map<TvKey, Integer> kept = new EnumMap<>(TvKey.class);
    private final int[] motion = new int[32];
    /** The service is gone. */
    public boolean dead;
    /** It answers no to a write of this key, of every one with {@link #refuses}. */
    public TvKey no;
    public boolean refuses;
    /** It says yes to a write and keeps the old value, of this key alone or of every one. */
    public TvKey loses;
    public boolean forgets;
    /** It has no value for this key. */
    public TvKey silent;

    public FakeTv() {
        for (TvKey k : TvKey.values()) kept.put(k, k.values.get(k.values.size() / 2));
        kept.put(TvKey.PICTURE_MODE, TvPicture.STANDARD);
        kept.put(TvKey.PC_MODE, 0);
    }

    /** What the service has, without a call. */
    public int has(TvKey key) { return key == TvKey.MOTION ? motion[kept.get(TvKey.PICTURE_MODE)] : kept.get(key); }

    /** Somebody else changes it: the stock before Lumen, the service itself. */
    public FakeTv with(TvKey key, int value) {
        if (key == TvKey.MOTION) motion[kept.get(TvKey.PICTURE_MODE)] = value;
        else kept.put(key, value);
        return this;
    }

    @Override public int get(TvKey key) throws TvException {
        if (dead || key == silent) throw new TvException(key + " not running");
        return has(key);
    }

    @Override public void set(TvKey key, int value) throws TvException {
        TvConfig.require(key, value);
        if (dead) throw new TvException(key + " not running");
        writes.add(key + " " + value);
        if (refuses || key == no) throw new TvException(key + " refused");
        if (!forgets && key != loses) with(key, value);
    }

    /** What the stock does with it, and a pause is a line of {@link #writes} too. */
    public TvPicture picture() { return new TvPicture(this, ms -> writes.add("wait " + ms), log::add); }
}
