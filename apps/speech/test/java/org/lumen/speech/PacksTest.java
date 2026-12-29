// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lumen.download.ReleaseServer;

/** A pack of a language on its way from a server that behaves as a real one does: only whole and right files ever count. */
final class PacksTest {
    private static final byte[] MODEL = ReleaseServer.random(300_000, 1), WORDS = ReleaseServer.random(100_000, 2);

    @TempDir Path root;
    private ReleaseServer model, words;
    private Packs packs;
    private Pack pack;

    @BeforeEach
    void start() throws Exception {
        model = new ReleaseServer(MODEL);
        words = new ReleaseServer(WORDS);
        packs = new Packs(root.toFile(), ReleaseServer.opener());
        pack = pack(ReleaseServer.sha(WORDS));
    }

    @AfterEach
    void stop() {
        model.stop();
        words.stop();
    }

    private Pack pack(String shaOfWords) throws Exception {
        return new Pack("xx", gone(), "", List.of(new Pack.Part("model", model.url(), MODEL.length, ReleaseServer.sha(MODEL)), new Pack.Part("words", words.url(), WORDS.length, shaOfWords)));
    }

    /** Our copy, which has none of the files unless a test says so. */
    private String gone() { return "http://127.0.0.1:1/"; }

    private Packs.Trouble.Kind trouble(Pack p) { return assertThrows(Packs.Trouble.class, () -> packs.bring(p, percent -> true)).kind; }

    @Test
    void aPackComesOnceAndIsReady() throws Exception {
        assertThat(packs.ready(pack)).isFalse();
        List<Integer> told = new ArrayList<>();
        packs.bring(pack, told::add);
        assertThat(packs.ready(pack)).isTrue();
        assertThat(told).isInOrder();
        assertThat(told).contains(75);
        assertThat(told.get(told.size() - 1)).isEqualTo(100);
        File dir = packs.directory(pack);
        assertThat(Files.readAllBytes(new File(dir, "model").toPath())).isEqualTo(MODEL);
        assertThat(dir.list()).asList().containsExactly("model", "words", "ready");
        int asked = model.stableHits.get();
        packs.bring(pack, percent -> true);
        assertThat(model.stableHits.get()).isEqualTo(asked);
    }

    /** The server has another file than the one that was reviewed: it is thrown away, and the pack is not there. */
    @Test
    void anotherFileIsNeverUsed() throws Exception {
        Pack other = pack(ReleaseServer.sha(MODEL));
        assertThat(trouble(other)).isEqualTo(Packs.Trouble.Kind.WRONG_FILE);
        assertThat(packs.ready(other)).isFalse();
        assertThat(packs.directory(other).list()).asList().containsExactly("model");
    }

    @Test
    void aFileThatWasSpoiledOnTheDiskComesAgain() throws Exception {
        packs.bring(pack, percent -> true);
        File model = new File(packs.directory(pack), "model");
        Files.write(model.toPath(), new byte[MODEL.length]);
        packs.bring(pack, percent -> true);
        assertThat(Files.readAllBytes(model.toPath())).isEqualTo(MODEL);
        Files.write(model.toPath(), new byte[10]);
        assertThat(packs.ready(pack)).isFalse();
    }

    /** Something that cannot be read lies in the place of a file. */
    @Test
    void whatCannotBeReadIsReplaced() throws Exception {
        File there = new File(root.toFile(), "odd/model");
        assertThat(there.mkdirs()).isTrue();
        byte[] data = ReleaseServer.random((int) there.length(), 5);
        model.data = data;
        packs.bring(new Pack("odd", gone(), "", List.of(new Pack.Part("model", model.url(), data.length, ReleaseServer.sha(data)))), percent -> true);
        assertThat(Files.readAllBytes(there.toPath())).isEqualTo(data);
    }

    @Test
    void aStopLeavesNoPackAndTheNextTimeGoesOn() throws Exception {
        assertThat(assertThrows(Packs.Trouble.class, () -> packs.bring(pack, percent -> percent <= 75)).kind).isEqualTo(Packs.Trouble.Kind.STOPPED);
        assertThat(packs.ready(pack)).isFalse();
        int asked = model.stableHits.get();
        packs.bring(pack, percent -> true);
        assertThat(packs.ready(pack)).isTrue();
        assertThat(model.stableHits.get()).isEqualTo(asked);          // that one was whole
    }

    /** Somebody who presses Cancel does not wait for a server that says nothing. */
    @Test
    void aStopWaitsForNoServer() {
        model.holdEnd = 1_000;
        assertThat(assertThrows(Packs.Trouble.class, () -> packs.bring(pack, percent -> false)).kind).isEqualTo(Packs.Trouble.Kind.STOPPED);
        assertThat(packs.ready(pack)).isFalse();
        model.holdEnd = 0;
    }

    @Test
    void whatIsThereAlreadyNeedsNoRoom() throws Exception {
        assertThat(packs.needed(pack)).isEqualTo(MODEL.length + WORDS.length + Packs.SPARE);
        assertThrows(Packs.Trouble.class, () -> packs.bring(pack, percent -> percent <= 75));
        assertThat(packs.needed(pack)).isAtMost(WORDS.length + Packs.SPARE);
        packs.bring(pack, percent -> true);
        assertThat(packs.needed(pack)).isEqualTo(Packs.SPARE);
    }

    @Test
    void withoutTheServerItIsTheNetwork() {
        model.gone = true;
        assertThat(trouble(pack)).isEqualTo(Packs.Trouble.Kind.NETWORK);
        assertThat(packs.ready(pack)).isFalse();
    }

    @Test
    void withoutRoomNothingIsAskedFor() throws Exception {
        Pack huge = new Pack("huge", gone(), "", List.of(new Pack.Part("model", model.url(), Long.MAX_VALUE / 2, "")));
        assertThat(trouble(huge)).isEqualTo(Packs.Trouble.Kind.ROOM);
        assertThat(model.stableHits.get()).isEqualTo(0);
        Files.write(root.resolve("file"), new byte[1]);
        assertThat(trouble(new Pack("file", gone(), "", pack.parts()))).isEqualTo(Packs.Trouble.Kind.ROOM);
    }

    /** A newer version of the app names other files: the old pack is not taken for them. */
    @Test
    void theMarkBelongsToItsFiles() throws Exception {
        packs.bring(pack, percent -> true);
        assertThat(packs.ready(pack(ReleaseServer.sha(MODEL)))).isFalse();
        packs.delete(pack);
        assertThat(packs.ready(pack)).isFalse();
        assertThat(packs.directory(pack).exists()).isFalse();
        packs.delete(pack);
    }

    /** The copy has the file: nobody asks the other place. A copy with another file is no harm, the right one comes from there. */
    @Test
    void theCopyIsAskedFirst() throws Exception {
        String copy = words.url();                                    // "/stable/" with any name behind it
        Pack p = new Pack("copy", copy.substring(0, copy.length() - 5), "", List.of(new Pack.Part("f.zip", model.url(), WORDS.length, ReleaseServer.sha(WORDS))));
        packs.bring(p, percent -> true);
        assertThat(packs.ready(p)).isTrue();
        assertThat(model.stableHits.get()).isEqualTo(0);
        Files.write(new File(packs.directory(p), "f.zip").toPath(), new byte[WORDS.length]);
        packs.bring(p, percent -> true);                              // it is spoiled, and only the copy has it
        assertThat(Files.readAllBytes(new File(packs.directory(p), "f.zip").toPath())).isEqualTo(WORDS);
        words.data = ReleaseServer.random(MODEL.length, 3);
        Pack q = new Pack("wrong", copy.substring(0, copy.length() - 5), "", List.of(new Pack.Part("f.zip", model.url(), MODEL.length, ReleaseServer.sha(MODEL))));
        packs.bring(q, percent -> true);
        assertThat(packs.ready(q)).isTrue();
        assertThat(model.stableHits.get()).isEqualTo(1);
    }
}
