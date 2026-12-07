/*
 * Host check of UxPlay's NTP client as the receiver library builds it (UxPlay/lib after
 * jni/patches/uxplay): raop_ntp talks to a scripted sender timing port on 127.0.0.1 whose clock
 * runs from an arbitrary epoch (as an iPhone's does: seconds since its boot + 1900->1970), and
 * a sender timestamp must then map to our wall clock. Every audio packet and video frame gets its
 * play time through raop_ntp_convert_remote_time(); while it returns 0 the receiver places sound
 * and picture at their arrival time instead, so Wi-Fi jitter reaches the output (lumen-0012
 * report on the RS30 Pro Flagship 2026-12-07: 18-36 % of the sound skipped with no packet lost).
 *
 * test/native/run.sh compiles it with UxPlay/lib (patched copy) when the sources are present
 * (apps/third_party is not in git: a runner without them prints SKIP).
 *
 * Copyright (C) 2026 Lumen OS project
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include <arpa/inet.h>
#include <netinet/in.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

#include "logger.h"
#include "raop.h"
#include "raop_ntp.h"

#define NS 1000000000ULL
#define SECS_1900_1970 2208988800ULL

static uint64_t realtime_ns(void) {
    struct timespec t;
    clock_gettime(CLOCK_REALTIME, &t);
    return (uint64_t) t.tv_sec * NS + (uint64_t) t.tv_nsec;
}

/* the sender's clock: booted 12345.5 s ago, NTP style (seconds + 1900->1970 in the upper word) */
static uint64_t g_boot_ns;
static uint64_t sender_ntp(void) {
    uint64_t ns = realtime_ns() - g_boot_ns;
    uint64_t sec = ns / NS + SECS_1900_1970;
    uint64_t frac = ((ns % NS) << 32) / NS;
    return (sec << 32) | frac;
}

static void put64(unsigned char *b, uint64_t v) {
    for (int i = 0; i < 8; i++) b[i] = (unsigned char) (v >> (56 - 8 * i));
}

static int g_fd = -1;
static volatile int g_quit = 0;
static volatile int g_answers = 0;

/* the sender's timing port: answers every request (type 0x52) with origin, receive, transmit */
static void *responder(void *arg) {
    (void) arg;
    unsigned char req[128], resp[32];
    while (!g_quit) {
        struct sockaddr_storage from;
        socklen_t fl = sizeof(from);
        ssize_t n = recvfrom(g_fd, req, sizeof(req), 0, (struct sockaddr *) &from, &fl);
        if (n < 32) continue;
        uint64_t t2 = sender_ntp();
        memset(resp, 0, sizeof(resp));
        resp[0] = 0x80;
        resp[1] = 0xd3;
        resp[3] = 0x07;
        memcpy(resp + 8, req + 24, 8); /* origin = the receiver's transmit time */
        put64(resp + 16, t2);
        put64(resp + 24, sender_ntp());
        if (sendto(g_fd, resp, sizeof(resp), 0, (struct sockaddr *) &from, fl) == (ssize_t) sizeof(resp)) g_answers++;
    }
    return NULL;
}

int main(void) {
    g_boot_ns = realtime_ns() - 12345500000000ULL;
    g_fd = socket(AF_INET, SOCK_DGRAM, 0);
    struct sockaddr_in a;
    memset(&a, 0, sizeof(a));
    a.sin_family = AF_INET;
    a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    socklen_t al = sizeof(a);
    struct timeval tv = {0, 100000};
    if (g_fd < 0 || bind(g_fd, (struct sockaddr *) &a, sizeof(a)) != 0 ||
        getsockname(g_fd, (struct sockaddr *) &a, &al) != 0 ||
        setsockopt(g_fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv)) != 0) {
        printf("FAIL ntp: no loopback socket for the sender\n");
        return 1;
    }
    pthread_t th;
    pthread_create(&th, NULL, responder, NULL);

    logger_t *lg = logger_init();
    logger_set_level(lg, LOGGER_WARNING);
    raop_callbacks_t cbs;
    memset(&cbs, 0, sizeof(cbs));
    timing_protocol_t tp = NTP;
    raop_ntp_t *ntp = raop_ntp_init(lg, &cbs, "127.0.0.1", 4, ntohs(a.sin_port), &tp);
    if (!ntp) {
        printf("FAIL ntp: raop_ntp_init\n");
        return 1;
    }
    unsigned short lport = 0;
    raop_ntp_start(ntp, &lport);

    /* a sender timestamp of "now" must map to our wall clock within 3 s of the start */
    int ok = 0;
    int64_t err = 0;
    for (int i = 0; i < 300 && !ok; i++) {
        usleep(10000);
        uint64_t raw = sender_ntp();
        uint64_t local_now = realtime_ns();
        uint64_t adj = raop_ntp_adjust_remote_timestamp_offset(ntp, raw, false);
        uint64_t remote_ns = raop_ntp_timestamp_to_nano_seconds(ntp, adj);
        uint64_t local = raop_ntp_convert_remote_time(ntp, remote_ns);
        if (local) {
            err = (int64_t) (local - local_now);
            ok = 1;
        }
    }
    raop_ntp_stop(ntp);
    raop_ntp_destroy(ntp);
    g_quit = 1;
    pthread_join(th, NULL);
    close(g_fd);
    logger_destroy(lg);

    if (!ok) {
        printf("FAIL ntp: the sender answered %d timing requests, yet no sender time maps to our clock after 3 s "
               "(raop_ntp_convert_remote_time() = 0: play times fall back to the arrival time)\n", g_answers);
        return 1;
    }
    if (err > 20000000LL || err < -20000000LL) {
        printf("FAIL ntp: a sender time of now maps %lld ms away from now\n", (long long) (err / 1000000));
        return 1;
    }
    printf("ntp: synced after %d answers, sender now -> local now %+lld us\n", g_answers, (long long) (err / 1000));
    return 0;
}
