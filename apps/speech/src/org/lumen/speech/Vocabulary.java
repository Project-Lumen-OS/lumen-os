// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * The parts of words that a recogniser writes with, and how likely each one is, out of the file of the program that made them (a ModelProto
 * of SentencePiece): the recogniser wants them as lines to divide a hinted word in the same way. Plain Java.
 */
final class Vocabulary {
    private static final int VARINT = 0, EIGHT = 1, BYTES = 2, FOUR = 5;

    private Vocabulary() {}

    /** "part TAB score" in each line. IOException: this is no such file. */
    static String lines(byte[] model) throws IOException {
        StringBuilder out = new StringBuilder();
        ByteBuffer b = ByteBuffer.wrap(model).order(ByteOrder.LITTLE_ENDIAN);
        try {
            while (b.hasRemaining()) {
                long key = varint(b);
                if (key == (1 << 3 | BYTES)) piece(cut(b), out);
                else skip(b, (int) (key & 7));
            }
        } catch (BufferUnderflowException | IllegalArgumentException | ArithmeticException e) {
            throw new IOException("the parts of words cannot be read", e);
        }
        if (out.length() == 0) throw new IOException("there are no parts of words");
        return out.toString();
    }

    private static void piece(ByteBuffer b, StringBuilder out) throws IOException {
        String text = "";
        float score = 0;
        while (b.hasRemaining()) {
            long key = varint(b);
            if (key == (1 << 3 | BYTES)) text = StandardCharsets.UTF_8.decode(cut(b)).toString();
            else if (key == (2 << 3 | FOUR)) score = b.getFloat();
            else skip(b, (int) (key & 7));
        }
        out.append(text).append('\t').append(score).append('\n');
    }

    static long varint(ByteBuffer b) {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            byte x = b.get();
            v |= (long) (x & 0x7f) << shift;
            if (x >= 0) return v;
        }
        throw new IllegalArgumentException("a number without an end");
    }

    private static ByteBuffer cut(ByteBuffer b) {
        int length = Math.toIntExact(varint(b));
        ByteBuffer part = b.slice().order(ByteOrder.LITTLE_ENDIAN);
        part.limit(length);
        b.position(b.position() + length);
        return part;
    }

    private static void skip(ByteBuffer b, int kind) throws IOException {
        switch (kind) {
            case VARINT -> varint(b);
            case EIGHT -> b.getLong();
            case BYTES -> cut(b);
            case FOUR -> b.getInt();
            default -> throw new IOException("a field of kind " + kind);
        }
    }
}
