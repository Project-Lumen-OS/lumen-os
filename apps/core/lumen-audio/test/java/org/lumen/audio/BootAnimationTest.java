// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/**
 * platform/image/bootanimation.zip as the player of Android 14 takes it. What it refuses stays black until Home comes, and nothing on the projector says why. That the entries are stored and
 * the form of the sound, the build of every image asks (LayerEditAnimation).
 */
final class BootAnimationTest {
    private static final int WIDTH = 152, HEIGHT = 248;
    /** Everything from here down is the word, which only stands there while the core breathes. */
    private static final int WORD = 156;

    @Test void thePlayerTakesItAndTheLoopHasNoStep() throws Exception {
        try (ZipFile zip = new ZipFile(new File(System.getProperty("lumen.root"), "platform/image/bootanimation.zip"))) {
            // width, height, frames in a second; c: to its end once, f: again and again, and out over 24 frames when Android is there
            assertThat(new String(bytes(zip, "desc.txt"), StandardCharsets.US_ASCII)).isEqualTo(WIDTH + " " + HEIGHT + " 60\nc 1 0 part0 #0A0908\nf 0 0 part1 24 #0A0908\n");
            List<BufferedImage> intro = frames(zip, "part0"), loop = frames(zip, "part1");
            assertThat(zip.size()).isEqualTo(intro.size() + loop.size() + 2);
            // the player keeps a texture of every frame until it ends
            assertWithMessage("bytes on the GPU").that((intro.size() + loop.size()) * WIDTH * HEIGHT * 4L).isAtMost(40_000_000L);
            assertWithMessage("the loop begins where the opening ends").that(pixels(loop.get(0), 0)).isEqualTo(pixels(intro.get(intro.size() - 1), 0));
            for (int i = 1; i < loop.size(); i++) assertWithMessage("the word in frame " + i).that(pixels(loop.get(i), WORD)).isEqualTo(pixels(loop.get(0), WORD));

            byte[] sound = bytes(zip, "part0/audio.wav");
            int[] pcm = BootSoundRules.pcm(sound);
            assertWithMessage("peak, as loud as the sound of the wake at most").that(BootSoundTest.peak(sound, pcm)).isLessThan(32768 / 2);
        }
    }

    private static List<BufferedImage> frames(ZipFile zip, String part) throws IOException {
        List<BufferedImage> frames = new ArrayList<>();
        for (String name; zip.getEntry(name = String.format("%s/%03d.png", part, frames.size())) != null; ) {
            BufferedImage frame = ImageIO.read(zip.getInputStream(zip.getEntry(name)));
            assertWithMessage(name).that(List.of(frame.getWidth(), frame.getHeight())).isEqualTo(List.of(WIDTH, HEIGHT));
            frames.add(frame);
        }
        assertWithMessage(part).that(frames).isNotEmpty();
        return frames;
    }

    private static int[] pixels(BufferedImage frame, int from) {
        return frame.getRGB(0, from, WIDTH, HEIGHT - from, null, 0, WIDTH);
    }

    private static byte[] bytes(ZipFile zip, String name) throws IOException {
        return zip.getInputStream(zip.getEntry(name)).readAllBytes();
    }
}
