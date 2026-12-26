/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** What a sender says about the song: tags with a length in front of each value, in one another. */
final class DmapTest {
    @Test void theSongIsRead() {
        byte[] song = tag("mlit", tag("minm", text(" Прощание ")), tag("asar", text("Кино")), tag("asal", text("Группа крови")), tag("astm", number(4, 271_000)), tag("mper", number(8, -1)));
        Dmap.Track track = Dmap.track(song);
        assertThat(track.title).isEqualTo("Прощание");
        assertThat(track.artist).isEqualTo("Кино");
        assertThat(track.album).isEqualTo("Группа крови");
        assertThat(track.durationMs).isEqualTo(271_000);
    }

    @Test void whatIsNotThereIsEmpty() {
        for (byte[] none : new byte[][] { null, {}, tag("mlit"), tag("mlit", tag("astm")) }) {
            Dmap.Track track = Dmap.track(none);
            assertThat(track.title + track.artist + track.album).isEmpty();
            assertThat(track.durationMs).isEqualTo(0);
        }
    }

    /** A message that is broken off, says it is longer than it is, or holds itself again and again, ends the reading and nothing else. */
    @Test void aBrokenMessageKeepsWhatCameBefore() {
        byte[] song = tag("mlit", tag("minm", text("A")), tag("asar", text("B")));
        for (int length = 0; length < song.length; length++) assertThat(Dmap.track(Arrays.copyOf(song, length)).artist).isEmpty();
        byte[] open = tag("mcon", tag("minm", text("A")), "asar".getBytes(StandardCharsets.US_ASCII), number(4, 0xffffffffL), text("B"));
        assertThat(Dmap.track(open).title).isEqualTo("A");
        assertThat(Dmap.track(open).artist).isEmpty();
        byte[] deep = tag("minm", text("A"));
        for (int i = 0; i < 5000; i++) deep = tag("mlcl", deep);
        assertThat(Dmap.track(deep).title).isEmpty();
        Random any = new Random(1226);
        for (int i = 0; i < 20_000; i++) {
            byte[] noise = new byte[any.nextInt(60)];
            any.nextBytes(noise);
            if (noise.length > 8) System.arraycopy(new byte[] { 'm', 'l', 'i', 't', 0, 0, 0 }, 0, noise, 0, 7);
            Dmap.track(noise);
        }
    }

    private static byte[] text(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    private static byte[] number(int bytes, long value) {
        byte[] all = ByteBuffer.allocate(8).putLong(value).array();
        return Arrays.copyOfRange(all, 8 - bytes, 8);
    }

    private static byte[] tag(String name, byte[]... parts) {
        ByteArrayOutputStream value = new ByteArrayOutputStream(), out = new ByteArrayOutputStream();
        for (byte[] part : parts) value.writeBytes(part);
        out.writeBytes(name.getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(number(4, value.size()));
        out.writeBytes(value.toByteArray());
        return out.toByteArray();
    }
}
