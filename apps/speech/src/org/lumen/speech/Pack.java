// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import java.util.List;

/**
 * The files of one language, {@code id} is their directory: where they are, and what each of them has to be. {@code copy} is the beginning of the addresses of our
 * copy on GitHub, {@code home} that of the place where their makers give them out. The copy is asked first: in some countries the servers behind the
 * other place give a few kilobytes and then nothing more. Plain Java.
 */
record Pack(String id, String copy, String home, List<Part> parts) {
    static final String ENCODER = "encoder.onnx", DECODER = "decoder.onnx", JOINER = "joiner.onnx", TOKENS = "tokens.txt", PIECES = "pieces.model";

    /** One file: its name here, where it lies below {@link #home}, its size and its SHA-256. */
    record Part(String name, String path, long size, String sha256) {}

    List<String> addresses(Part p) { return List.of(copy + p.name, home + p.path); }

    /** All that is downloaded. */
    long size() { return parts.stream().mapToLong(Part::size).sum(); }

    /** Another set of files is another pack, also under the same names. */
    String fingerprint() {
        StringBuilder b = new StringBuilder();
        for (Part p : parts) b.append(p.name).append(' ').append(p.sha256).append('\n');
        return b.toString();
    }
}
