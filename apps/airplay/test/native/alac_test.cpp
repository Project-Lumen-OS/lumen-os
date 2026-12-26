/*
 * The decoder of Apple Lossless with our patch, over packets that no encoder has made. It gets them as jni/glue/audio_engine.cpp gives them: with zeros behind the end for a
 * whole frame, because the decoder looks at the end of its input only between two parts. The sanitizer sees a write behind the sound.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <vector>

#include "ALACBitUtilities.h"
#include "ALACDecoder.h"

namespace {

constexpr int kFrames = 352, kChannels = 2, kRate = 44100;

struct Bits { /* writes the fields of a packet */
    std::vector<uint8_t> bytes;
    int used = 0;
    void put(uint32_t value, int count) {
        for (int i = count - 1; i >= 0; i--, used++) {
            if (used % 8 == 0) bytes.push_back(0);
            bytes.back() |= (uint8_t) ((value >> i & 1) << (7 - used % 8));
        }
    }
};

int decode(ALACDecoder &decoder, const std::vector<uint8_t> &packet, std::vector<int16_t> &sound, uint32_t &frames) {
    std::vector<uint8_t> in(packet);
    in.resize(packet.size() + kFrames * kChannels * 4 + 64);
    /* exactly as long as the player's */
    std::unique_ptr<int16_t[]> out(new int16_t[kFrames * kChannels]());
    BitBuffer bits;
    BitBufferInit(&bits, in.data(), (uint32_t) packet.size());
    frames = 0;
    int ret = decoder.Decode(&bits, (uint8_t *) out.get(), kFrames, kChannels, &frames);
    sound.assign(out.get(), out.get() + kFrames * kChannels);
    return ret;
}

/* The head of a pair of channels: [frames] 0 = a whole frame, and [plain] = its samples are not compressed. */
Bits pair(uint32_t frames, bool plain) {
    Bits b;
    b.put(1, 3); /* ID_CPE */
    b.put(0, 4);
    b.put(0, 12);
    b.put(frames ? 1 : 0, 1);
    b.put(0, 2);
    b.put(plain ? 1 : 0, 1);
    if (frames) b.put(frames, 32);
    return b;
}

} // namespace

int main() {
    uint8_t cookie[24] = { 0, 0, kFrames >> 8, kFrames & 255, 0, 16, 40, 10, 14, kChannels, 0, 255, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, kRate >> 8, kRate & 255 };
    int failures = 0;
    std::vector<int16_t> sound;
    uint32_t frames = 0;
    ALACDecoder decoder;
    if (decoder.Init(cookie, sizeof(cookie)) != 0) { printf("the decoder does not start\n"); return 1; }

    /* A frame as it is, to see that the packets of this test are real ones. */
    Bits good = pair(0, true);
    for (int i = 0; i < kFrames; i++) { good.put((uint16_t) (i * 3), 16); good.put((uint16_t) -i, 16); }
    good.put(7, 3); /* ID_END */
    if (decode(decoder, good.bytes, sound, frames) != 0 || frames != kFrames || sound[20] != 30 || sound[21] != -10) {
        printf("a frame that is not compressed comes out as %u frames, %d %d\n", frames, sound[20], sound[21]);
        failures++;
    }
    /* A part of a frame that says it is longer than a frame. */
    for (uint32_t many : { 353u, 4096u, 65536u, 0x7fffffffu, 0xffffffffu }) for (bool plain : { true, false }) {
        Bits b = pair(many, plain);
        for (int i = 0; i < 400; i++) b.put((uint32_t) rand(), 16);
        if (decode(decoder, b.bytes, sound, frames) == 0 && frames > (uint32_t) kFrames) { printf("%u frames are taken\n", many); failures++; }
    }
    srand(1226);
    for (int round = 0; round < 60000; round++) {
        Bits b = round % 4 ? pair(round % 4 == 1 ? 0 : 1 + rand() % kFrames, round % 8 == 1) : Bits();
        for (int i = 0, n = rand() % 700; i < n; i++) b.put((uint32_t) rand(), 1 + rand() % 16);
        if (b.bytes.empty()) continue;
        decode(decoder, b.bytes, sound, frames);
    }
    return failures ? 1 : 0;
}
