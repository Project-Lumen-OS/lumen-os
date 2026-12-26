/*
 * The packets of the sound between the network and the player: raop_buffer of UxPlay with our patches z9x-0010 and z9x-0011. They come twice, in another order, late
 * or never. What is asked for again, how long a missing one holds the others back, and that a number which begins anew after 65535 changes nothing.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>

#include "check.h"
#include "logger.h"
#include "raop_buffer.h"

#define FRAMES 352 /* of one packet of ALAC, 8 ms */

static logger_t *quiet;
static raop_buffer_t *buffer;
static const unsigned char key[16] = { 1, 2, 3 }, iv[16] = { 4, 5, 6 };
static char asked[256];
static uint64_t deadline; /* 0 = the player cannot tell one */
static uint32_t deadline_of;

static uint64_t now_ns(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (uint64_t) t.tv_sec * 1000000000ull + (uint64_t) t.tv_nsec;
}
static uint64_t on_deadline(void *opaque, uint32_t rtp) { (void) opaque; deadline_of = rtp; return deadline; }
static int on_resend(void *opaque, unsigned short first, unsigned short count) {
    (void) opaque;
    snprintf(asked + strlen(asked), sizeof(asked) - strlen(asked), "%u+%u ", first, count);
    return 0;
}
static const char *missing(void) {
    asked[0] = '\0';
    raop_buffer_handle_resends(buffer, on_resend, NULL);
    return asked;
}

static void fresh(void) {
    if (buffer) raop_buffer_destroy(buffer);
    buffer = raop_buffer_init(quiet, key, iv);
    deadline = 0;
}
/* A packet whose sound is its own number. Less than 16 bytes are not encrypted. */
static int put(int number, bool resent) {
    unsigned short seq = (unsigned short) number;
    uint32_t rtp = (uint32_t) number * FRAMES;
    unsigned char packet[] = { 0x80, 0x60, seq >> 8, seq & 255, rtp >> 24, rtp >> 16 & 255, rtp >> 8 & 255, rtp & 255, 0, 0, 0, 0, seq >> 8, seq & 255, 7 };
    return resent ? raop_buffer_enqueue_resent(buffer, packet, sizeof(packet)) : raop_buffer_enqueue(buffer, packet, sizeof(packet), 1);
}
/* The number of the next packet for the player, -1 if it has to wait. */
static int take(void) {
    unsigned int length = 0;
    uint32_t rtp = 0;
    unsigned short seq = 0;
    unsigned char *sound = raop_buffer_dequeue(buffer, &length, &rtp, &seq, 0, on_deadline, NULL);
    if (!sound) return -1;
    CHECK(length == 3 && (sound[0] << 8 | sound[1]) == seq && sound[2] == 7, "packet %u has the sound of another one", seq);
    free(sound);
    return seq;
}
static raop_buffer_resend_stats_t stats(void) {
    raop_buffer_resend_stats_t all;
    raop_buffer_take_resend_stats(buffer, &all);
    return all;
}

static void the_order_is_restored(void) {
    static const int come[] = { 10, 12, 11, 11, 14, 13, 12 };
    fresh();
    for (size_t i = 0; i < sizeof(come) / sizeof(*come); i++) put(come[i], false);
    for (int i = 10; i < 15; i++) CHECK(take() == i, "packet %d is not the next one", i);
    CHECK(take() == -1, "there is a packet too many");
    CHECK(put(12, false) == 0 && take() == -1, "a packet is played that was played before");
}

static void a_gap_is_asked_for_and_filled(void) {
    fresh();
    for (int i = 0; i < 12; i++) if (i != 3 && i != 4 && i != 8) put(i, false);
    CHECK(!strcmp(missing(), "3+2 8+1 "), "asked for %s", asked);
    CHECK(!strcmp(missing(), ""), "asked for %s at once again", asked);
    jump_ms(51);
    CHECK(!strcmp(missing(), "3+2 8+1 "), "asked again for %s", asked);
    for (int i = 0; i < 3; i++) CHECK(take() == i, "packet %d is not the next one", i);
    CHECK(take() == -1, "the gap is skipped at once");
    put(3, true);
    put(4, true);
    put(8, true);
    for (int i = 3; i < 12; i++) CHECK(take() == i, "packet %d is not the next one", i);
    raop_buffer_resend_stats_t all = stats();
    CHECK(all.requested == 3 && all.received == 3 && !all.late && !all.given_up, "counted %u %u %u %u", all.requested, all.received, all.late, all.given_up);
}

/* A lost packet holds the sound back until it would have to play, and no longer. */
static void a_lost_packet_is_given_up_in_time(void) {
    fresh();
    for (int i = 0; i < 9; i++) if (i != 4 && i != 5) put(i, false);
    missing();
    for (int i = 0; i < 4; i++) take();
    deadline = now_ns() + 700000000ull;
    CHECK(take() == -1 && deadline_of == 4 * FRAMES, "asked when the sound of %u has to play", deadline_of);
    jump_ms(600);
    CHECK(take() == -1, "the gap is given up early");
    jump_ms(200);
    CHECK(take() == 6, "the sound does not go on after the gap");
    CHECK(put(4, true) == 0 && take() == 7 && take() == 8 && take() == -1, "a packet that came too late is played");
    raop_buffer_resend_stats_t all = stats();
    CHECK(all.requested == 2 && !all.received && all.late == 1 && all.given_up == 2, "counted %u %u %u %u", all.requested, all.received, all.late, all.given_up);

    /* Without a deadline from the player it is a tenth of a second. */
    deadline = 0;
    put(10, false);
    CHECK(take() == -1, "the gap is skipped at once");
    jump_ms(90);
    CHECK(take() == -1, "the gap is given up early");
    jump_ms(20);
    CHECK(take() == 10, "the sound does not go on after the gap");
}

static void the_numbers_begin_anew(void) {
    fresh();
    for (int i = 65530; i < 65546; i++) if (i != 65535 && i != 65536) put(i, false);
    CHECK(!strcmp(missing(), "65535+2 "), "asked for %s", asked);
    put(65536, true);
    put(65535, true);
    for (int i = 65530; i < 65546; i++) CHECK(take() == (i & 0xffff), "packet %d is not the next one", i & 0xffff);
}

/* A sender that goes on somewhere else, and packets of any size. */
static void nothing_breaks_it(void) {
    fresh();
    for (int i = 0; i < 5; i++) put(i, false);
    put(5000, false);
    CHECK(take() == 5000 && take() == -1, "the sound does not go on where the sender does");
    int seq = 5001;
    for (int length = 0; length <= 40000; length += length < 80 ? 1 : 1777) {
        unsigned char *exact = malloc(length ? length : 1);
        memset(exact, 0x55, length);
        if (length >= 4) { exact[2] = (unsigned char) (seq >> 8); exact[3] = (unsigned char) seq; }
        int got = raop_buffer_enqueue(buffer, exact, (unsigned short) length, 1);
        CHECK(got == (length < 12 || length > RAOP_PACKET_LEN ? -1 : length == 12 ? 0 : 1), "%d bytes give %d", length, got);
        free(exact);
        if (got != 1) continue;
        unsigned int size = 0;
        uint32_t rtp;
        unsigned short number;
        void *sound = raop_buffer_dequeue(buffer, &size, &rtp, &number, 0, on_deadline, NULL);
        CHECK(sound && size == (unsigned) length - 12 && number == seq, "%d bytes come out as %u", length, size);
        free(sound);
        seq++;
    }
    /* Any order at all: whatever comes out is newer than what came out before. */
    fresh();
    srand(1226);
    int last = -1, base = 0;
    for (int i = 0; i < 200000; i++) {
        base += rand() % 3 == 0;
        put(base + rand() % 300, rand() % 2);
        if (rand() % 4 == 0) jump_ms(rand() % 60);
        if (rand() % 8 == 0) missing();
        int got = take();
        if (got >= 0) {
            CHECK(last < 0 || (short) (got - last) > 0, "packet %d comes after %d", got, last);
            last = got;
        }
        if (failures > 5) return;
    }
}

int main(void) {
    static const test_t tests[] = { { "the order is restored", the_order_is_restored }, { "a gap is asked for and filled", a_gap_is_asked_for_and_filled },
        { "a lost packet is given up in time", a_lost_packet_is_given_up_in_time }, { "the numbers begin anew", the_numbers_begin_anew }, { "nothing breaks it", nothing_breaks_it } };
    quiet = logger_init();
    logger_set_level(quiet, LOGGER_EMERG);
    int ret = run_all(tests, sizeof(tests) / sizeof(*tests));
    raop_buffer_destroy(buffer);
    logger_destroy(quiet);
    return ret;
}
