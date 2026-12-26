/*
 * What the tests of the server share: a check that goes on after a fault, the list of the tests, and a clock that a test moves. CLOCK_MONOTONIC is moved in every
 * source that is linked with -Wl,--wrap=clock_gettime, so nobody waits for a lock or a packet.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#ifndef LUMEN_TEST_CHECK_H
#define LUMEN_TEST_CHECK_H

#include <stdint.h>
#include <stdio.h>
#include <time.h>

static int failures;
static const char *running;
#define CHECK(what, ...) do { if (!(what)) { failures++; printf("%s, line %d: ", running, __LINE__); printf(__VA_ARGS__); printf("\n"); } } while (0)

static volatile int64_t moved_ns;
int __real_clock_gettime(clockid_t id, struct timespec *t);
int __wrap_clock_gettime(clockid_t id, struct timespec *t) {
    int ret = __real_clock_gettime(id, t);
    if (id == CLOCK_MONOTONIC) {
        int64_t ns = t->tv_nsec + moved_ns % 1000000000;
        t->tv_sec += moved_ns / 1000000000 + ns / 1000000000;
        t->tv_nsec = ns % 1000000000;
    }
    return ret;
}
static inline void jump_ms(int64_t ms) { moved_ns += ms * 1000000; }

typedef struct { const char *name; void (*test)(void); } test_t;
static inline int run_all(const test_t *tests, size_t count) {
    setvbuf(stdout, NULL, _IONBF, 0);
    for (size_t i = 0; i < count; i++) {
        running = tests[i].name;
        tests[i].test();
    }
    return failures ? 1 : 0;
}

#endif
