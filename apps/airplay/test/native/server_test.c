/*
 * The server of Lumen AirPlay as a sender in the network sees it: UxPlay/lib with our patches, on 127.0.0.1, and here a sender that talks to it. It asks who may
 * pair in the mode with a code, what somebody may do who has not paired, how long wrong codes lock it, and whether any request ends the process, for that takes
 * the receiver away from everybody. The clock that only goes forward is moved by the test (jump), so no lock is waited for.
 *
 * The pairing is SRP-6a with the group of 2048 bit of RFC 5054 and SHA-1, whose key is twice as long, as Apple has it, and then the keys of both sides under
 * AES-GCM. The sender's half is written here once more from that description, not taken from UxPlay.
 *
 * NativeServerTest compiles it with the address sanitizer: a read behind the end of what a sender has sent is an error too.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include <arpa/inet.h>
#include <netinet/in.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

#include <openssl/bn.h>
#include <openssl/rand.h>
#include <openssl/sha.h>
#include <plist/plist.h>

#include "check.h"
#include "crypto.h"
#include "dnssd.h"
#include "pairing.h"
#include "raop.h"

#define FIXED_CODE 14321 /* the glue gives a code of the user as 10000 + code, and 0 for a new one each time */
#define DEVICE "AA:BB:CC:DD:EE:01"
#define PLIST "application/x-apple-binary-plist"

static void jump(int seconds) { jump_ms(seconds * 1000ll); }

/* ---- the server and what it tells the app ---- */
static raop_t *server;
static dnssd_t *names;
static unsigned short port;
static char shown[8];
static int shown_count, locked_seconds;
static bool admit = true;
static char trusted[64];

/* What the app does with a picture, a sound and a video is not asked here, but every call has somebody who takes it, as in jni/glue/raop_callbacks.cpp. */
static void on_audio(void *cls, raop_ntp_t *ntp, audio_decode_struct *data) { (void) cls; (void) ntp; (void) data; }
static void on_video(void *cls, raop_ntp_t *ntp, video_decode_struct *data) { (void) cls; (void) ntp; (void) data; }
static void on_log(void *cls, int level, const char *text) { (void) cls; (void) level; if (getenv("LOG")) printf("  %s\n", text); }
static void on_event(void *cls) { (void) cls; }
static double on_volume(void *cls) { (void) cls; return -15.0; }
static void on_float(void *cls, float value) { (void) cls; (void) value; }
static void on_reason(void *cls, int reason) { (void) cls; (void) reason; }
static void on_reset(void *cls, reset_type_t type) { (void) cls; (void) type; }
static void on_bytes(void *cls, const void *data, int length) { /* reads all of it, for the sanitizer */
    (void) cls;
    volatile unsigned char sum = 0;
    for (int i = 0; i < length; i++) sum += ((const unsigned char *) data)[i];
}
static void on_remote(void *cls, const char *id, const char *remote) { (void) cls; (void) id; (void) remote; }
static void on_progress(void *cls, uint32_t *start, uint32_t *now, uint32_t *end) { (void) cls; (void) start; (void) now; (void) end; }
static void on_format(void *cls, unsigned char *type, unsigned short *frames, bool *screen, bool *media, uint64_t *format) {
    (void) cls; (void) type; (void) frames; (void) screen; (void) media; (void) format;
}
static void on_size(void *cls, float *a, float *b, float *c, float *d) { (void) cls; (void) a; (void) b; (void) c; (void) d; }
static void on_running(void *cls, bool on) { (void) cls; (void) on; }
static int on_codec(void *cls, video_codec_t codec) { (void) cls; (void) codec; return 0; }
static void on_play(void *cls, const char *place, const float at) { (void) cls; (void) place; (void) at; }
static void on_info(void *cls, playback_info_t *info) { (void) cls; memset(info, 0, sizeof(*info)); }
static float on_remove(void *cls) { (void) cls; return 0; }
static void on_pin(void *cls, char *pin) { (void) cls; snprintf(shown, sizeof(shown), "%s", pin); shown_count++; }
static void on_lockout(void *cls, int seconds) { (void) cls; locked_seconds = seconds; }
static bool on_admit(void *cls, const unsigned char *local, int local_len, const unsigned char *remote, int remote_len) {
    (void) cls; (void) local; (void) local_len; (void) remote; (void) remote_len;
    return admit;
}
static bool on_check(void *cls, const char *key) { (void) cls; return trusted[0] && !strcmp(key, trusted); }

static void start(int pin) {
    raop_callbacks_t calls;
    memset(&calls, 0, sizeof(calls));
    calls.audio_process = on_audio;
    calls.video_process = on_video;
    calls.video_pause = calls.video_resume = calls.conn_feedback = calls.conn_init = calls.conn_destroy = on_event;
    calls.audio_flush = calls.video_flush = calls.audio_stop_coverart_rendering = calls.on_video_stop = on_event;
    calls.conn_reset = on_reason;
    calls.video_reset = on_reset;
    calls.audio_set_client_volume = on_volume;
    calls.audio_set_volume = on_float;
    calls.audio_set_metadata = calls.audio_set_coverart = on_bytes;
    calls.audio_remote_control_id = on_remote;
    calls.audio_set_progress = on_progress;
    calls.audio_get_format = on_format;
    calls.video_report_size = on_size;
    calls.mirror_video_running = on_running;
    calls.video_set_codec = on_codec;
    calls.on_video_play = on_play;
    calls.on_video_scrub = calls.on_video_rate = on_float;
    calls.on_video_acquire_playback_info = on_info;
    calls.on_video_playlist_remove = on_remove;
    calls.display_pin = on_pin;
    calls.pin_lockout = on_lockout;
    calls.conn_admit = on_admit;
    calls.check_register = on_check;
    shown[0] = trusted[0] = '\0';
    shown_count = locked_seconds = 0;
    admit = true;
    server = raop_init(&calls);
    raop_set_log_callback(server, on_log, NULL);
    raop_set_log_level(server, getenv("LOG") ? LOGGER_DEBUG : LOGGER_INFO); /* the level of the app */
    raop_init2(server, 1, "02:00:00:00:00:01", "");
    raop_set_plist(server, "hls", 1);
    if (pin >= 0) raop_set_plist(server, "pin", pin);
    int error = 0;
    names = dnssd_init("Lumen", 5, "\x02\x00\x00\x00\x00\x01", 6, pin >= 0 ? 1 : 0, &error);
    raop_set_dnssd(server, names);
    port = 0;
    if (raop_start_httpd(server, &port) < 0 || !port) { printf("the server does not start\n"); exit(2); }
    raop_set_port(server, port);
}

static void stop(void) {
    raop_destroy(server);
    dnssd_destroy(names);
}

/* ---- the sender ---- */
typedef struct {
    int code; /* 0 = the server has closed the connection without an answer */
    int length;
    char type[80];
    unsigned char body[16384];
} answer_t;

static int dial(void) {
    int fd = socket(AF_INET, SOCK_STREAM, 0);
    struct sockaddr_in to = { .sin_family = AF_INET, .sin_port = htons(port) };
    to.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    struct timeval limit = { .tv_sec = 10 };
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &limit, sizeof(limit));
    if (connect(fd, (struct sockaddr *) &to, sizeof(to))) { close(fd); return -1; }
    return fd;
}

/* One request with the headers [more], each with its end of line, and the answer to it. */
static answer_t *ask(int fd, const char *line, const char *more, const void *body, int length) {
    static answer_t answer;
    static char text[32768];
    memset(&answer, 0, sizeof(answer));
    int n = snprintf(text, sizeof(text), "%s\r\n%s", line, more);
    if (length) n += snprintf(text + n, sizeof(text) - n, "Content-Length: %d\r\n", length);
    n += snprintf(text + n, sizeof(text) - n, "\r\n");
    if (length) memcpy(text + n, body, length);
    if (send(fd, text, n + length, MSG_NOSIGNAL) != n + length) return &answer;
    int got = 0;
    char *end = NULL;
    while (!end) {
        ssize_t part = recv(fd, text + got, sizeof(text) - 1 - got, 0);
        if (part <= 0) return &answer;
        got += (int) part;
        text[got] = '\0';
        end = strstr(text, "\r\n\r\n");
    }
    char *size = strcasestr(text, "Content-Length: "), *type = strcasestr(text, "Content-Type: ");
    int want = size && size < end ? atoi(size + 16) : 0;
    if (type && type < end) sscanf(type + 14, "%79[^\r]", answer.type);
    int have = got - (int) (end + 4 - text);
    if (want > (int) sizeof(answer.body)) want = sizeof(answer.body);
    memcpy(answer.body, end + 4, have < want ? have : want);
    while (have < want) {
        ssize_t part = recv(fd, answer.body + have, want - have, 0);
        if (part <= 0) break;
        have += (int) part;
    }
    answer.length = want;
    sscanf(text, "%*s %d", &answer.code);
    return &answer;
}

static answer_t *rtsp(int fd, const char *line, const char *type, const void *body, int length) {
    static int number;
    char full[256], more[256];
    snprintf(full, sizeof(full), "%s RTSP/1.0", line);
    snprintf(more, sizeof(more), "CSeq: %d\r\n%s%s%s", ++number, type ? "Content-Type: " : "", type ? type : "", type ? "\r\n" : "");
    return ask(fd, full, more, body, length);
}

static answer_t *http(int fd, const char *line, const char *type, const void *body, int length) {
    char full[256], more[256];
    snprintf(full, sizeof(full), "%s HTTP/1.1", line);
    snprintf(more, sizeof(more), "X-Apple-Session-ID: 1bd6ceeb-fffd-456c-a09c-996053a7a08c\r\n%s%s%s", type ? "Content-Type: " : "", type ? type : "", type ? "\r\n" : "");
    return ask(fd, full, more, body, length);
}

/* A property list of texts and data: NULL ends it. A length of -1 says that the value is a text. */
typedef struct { const char *key; const void *value; int length; } item_t;
static answer_t *rtsp_list(int fd, const char *line, const item_t *items) {
    plist_t list = plist_new_dict();
    for (; items->key; items++)
        plist_dict_set_item(list, items->key, items->length < 0 ? plist_new_string(items->value) : plist_new_data(items->value, items->length));
    char *packed = NULL;
    uint32_t length = 0;
    plist_to_bin(list, &packed, &length);
    answer_t *answer = rtsp(fd, line, PLIST, packed, (int) length);
    plist_mem_free(packed);
    plist_free(list);
    return answer;
}

static int data_of(const answer_t *answer, const char *key, unsigned char *into, int room) {
    plist_t list = NULL;
    char *value = NULL;
    uint64_t length = 0;
    plist_from_bin((const char *) answer->body, answer->length, &list);
    plist_t node = plist_dict_get_item(list, key);
    if (node) plist_get_data_val(node, &value, &length);
    if (length > (uint64_t) room) length = 0;
    if (length) memcpy(into, value, length);
    plist_mem_free(value);
    plist_free(list);
    return (int) length;
}

/* ---- the sender's half of the pairing ---- */
static const char GROUP[] =
    "AC6BDB41324A9A9BF166DE5E1389582FAF72B6651987EE07FC3192943DB56050A37329CBB4A099ED8193E0757767A13DD52312AB4B03310DCD7F48A9DA04FD50E8083969EDB767B0CF60"
    "95179A163AB3661A05FBD5FAAAE82918A9962F0B93B855F97993EC975EEAA80D740ADBF4FF747359D041D5C33EA71D281E446B14773BCA97B43A23FB801676BD207A436C6481F1D2B907"
    "8717461A5B9D32E688F87748544523B524B0D57D5EA77A2775D2ECFA032CFBDBF52FB3786160279004E57AE6AF874E7303CE53299CCC041C7BC308D82A5698F3A8D0C38271AE35F8E9DB"
    "FBB694B5C803D89F7AE435DE236D525F54759B65E372FCD68EF20FA7111F9E4AFF73";
#define WIDE 256

typedef struct {
    unsigned char a[WIDE], m[20], k[40], proof[20];
    int a_length;
} srp_t_client;

typedef struct { const void *data; size_t length; } part_t;
static void sha1(unsigned char out[20], const part_t *parts) {
    SHA_CTX hash;
    SHA1_Init(&hash);
    for (; parts->data; parts++) SHA1_Update(&hash, parts->data, parts->length);
    SHA1_Final(out, &hash);
}
#define SHA1_OF(out, ...) sha1(out, (part_t[]) { __VA_ARGS__, { NULL, 0 } })

static void srp_answer(const char *code, const unsigned char *salt, int salt_length, const unsigned char *b, int b_length, srp_t_client *out) {
    BN_CTX *space = BN_CTX_new();
    BIGNUM *n = NULL, *g = BN_new(), *secret = BN_new(), *pub = BN_new(), *t = BN_new(), *s = BN_new(), *theirs = BN_bin2bn(b, b_length, NULL);
    unsigned char hn[20], hg[20], hu[20], ident[20], x[20], u[20], k[20], raw[32], nb[WIDE], gb[WIDE], ab[WIDE], bb[WIDE], sb[WIDE], two = 2;
    BN_hex2bn(&n, GROUP);
    BN_set_word(g, 2);
    RAND_bytes(raw, sizeof(raw));
    BN_bin2bn(raw, sizeof(raw), secret);
    BN_mod_exp(pub, g, secret, n, space);
    BN_bn2bin_padded(nb, WIDE, n);
    BN_bn2bin_padded(gb, WIDE, g);
    BN_bn2bin_padded(ab, WIDE, pub);
    BN_bn2bin_padded(bb, WIDE, theirs);
    SHA1_OF(k, { nb, WIDE }, { gb, WIDE });
    SHA1_OF(u, { ab, WIDE }, { bb, WIDE });
    SHA1_OF(ident, { DEVICE, strlen(DEVICE) }, { ":", 1 }, { code, strlen(code) });
    SHA1_OF(x, { salt, (size_t) salt_length }, { ident, 20 });
    BIGNUM *xn = BN_bin2bn(x, 20, NULL), *un = BN_bin2bn(u, 20, NULL), *kn = BN_bin2bn(k, 20, NULL);
    /* S = (B - k g^x) ^ (a + u x) */
    BN_mod_exp(t, g, xn, n, space);
    BN_mod_mul(t, t, kn, n, space);
    BN_mod_sub(t, theirs, t, n, space);
    BN_mul(un, un, xn, space);
    BN_add(un, un, secret);
    BN_mod_exp(s, t, un, n, space);
    size_t s_length = BN_bn2bin(s, sb);
    out->a_length = (int) BN_bn2bin(pub, out->a);
    SHA1_OF(out->k, { sb, s_length }, { "\0\0\0\0", 4 });
    SHA1_OF(out->k + 20, { sb, s_length }, { "\0\0\0\1", 4 });
    SHA1_OF(hn, { nb, WIDE });
    SHA1_OF(hg, { &two, 1 });
    SHA1_OF(hu, { DEVICE, strlen(DEVICE) });
    for (int i = 0; i < 20; i++) hn[i] ^= hg[i];
    SHA1_OF(out->m, { hn, 20 }, { hu, 20 }, { salt, (size_t) salt_length }, { out->a, (size_t) out->a_length }, { b, (size_t) b_length }, { out->k, 40 });
    SHA1_OF(out->proof, { out->a, (size_t) out->a_length }, { out->m, 20 }, { out->k, 40 });
    BN_free(n); BN_free(g); BN_free(secret); BN_free(pub); BN_free(t); BN_free(s); BN_free(theirs); BN_free(xn); BN_free(un); BN_free(kn);
    BN_CTX_free(space);
}

static void aes_part(const char *salt, const unsigned char *secret, int length, unsigned char out[16]) {
    unsigned char hash[SHA512_DIGEST_LENGTH];
    SHA512_CTX sum;
    SHA512_Init(&sum);
    SHA512_Update(&sum, salt, strlen(salt));
    SHA512_Update(&sum, secret, length);
    SHA512_Final(hash, &sum);
    memcpy(out, hash, 16);
}

/* The third step: our key for signatures under the key [k] of the SRP. Returns the code of the answer. */
static int send_key(int fd, const unsigned char k[40]) {
    unsigned char key[16], iv[16], mine[32], packed[32], tag[16];
    aes_part("Pair-Setup-AES-Key", k, 40, key);
    aes_part("Pair-Setup-AES-IV", k, 40, iv);
    iv[15]++;
    RAND_bytes(mine, sizeof(mine));
    gcm_encrypt(mine, sizeof(mine), packed, key, iv, tag);
    return rtsp_list(fd, "POST /pair-setup-pin", (item_t[]) { { "epk", packed, 32 }, { "authTag", tag, 16 }, { NULL, NULL, 0 } })->code;
}

static int first_step(int fd, unsigned char salt[16], unsigned char b[WIDE], int *b_length) {
    answer_t *answer = rtsp_list(fd, "POST /pair-setup-pin", (item_t[]) { { "method", "pin", -1 }, { "user", DEVICE, -1 }, { NULL, NULL, 0 } });
    if (answer->code != 200) return answer->code;
    CHECK(data_of(answer, "salt", salt, 16) == 16, "the salt has not 16 bytes");
    *b_length = data_of(answer, "pk", b, WIDE);
    return 200;
}

/* The three steps with [code]. Returns the code of the first answer that is no 200. */
static int pair(int fd, const char *code) {
    unsigned char salt[16], b[WIDE], proof[64];
    int b_length = 0, ret = first_step(fd, salt, b, &b_length);
    if (ret != 200) return ret;
    srp_t_client mine;
    srp_answer(code, salt, 16, b, b_length, &mine);
    answer_t *answer = rtsp_list(fd, "POST /pair-setup-pin", (item_t[]) { { "pk", mine.a, mine.a_length }, { "proof", mine.m, 20 }, { NULL, NULL, 0 } });
    if (answer->code != 200) return answer->code;
    CHECK(data_of(answer, "proof", proof, 64) == 20 && !memcmp(proof, mine.proof, 20), "the server does not prove that it knows the code");
    return send_key(fd, mine.k);
}

/* The proof of the own key, after which a sender may show something. [known] puts the key among the trusted ones. Returns true if the server believes it. */
static bool verify(int fd, bool known) {
    int fresh = 0;
    char *text = NULL;
    unsigned char hello[68] = { 1 }, both[64], signature[68] = { 0 }, nothing[64] = { 0 }, secret[32], key[16], iv[16];
    x25519_key_t *own = x25519_key_generate();
    ed25519_key_t *sign = ed25519_key_generate(known ? "known" : "unknown", "", &fresh);
    x25519_key_get_raw(hello + 4, own);
    ed25519_key_get_raw(hello + 36, sign);
    if (known) {
        ed25519_pk_to_base64(hello + 36, &text);
        snprintf(trusted, sizeof(trusted), "%s", text);
        free(text);
    }
    answer_t *answer = rtsp(fd, "POST /pair-verify", "application/octet-stream", hello, sizeof(hello));
    bool good = answer->code == 200 && answer->length == 96;
    if (good) {
        x25519_key_t *theirs = x25519_key_from_raw(answer->body);
        x25519_derive_secret(secret, own, theirs);
        memcpy(both, hello + 4, 32);
        memcpy(both + 32, answer->body, 32);
        ed25519_sign(signature + 4, 64, both, 64, sign);
        aes_part("Pair-Verify-AES-Key", secret, 32, key);
        aes_part("Pair-Verify-AES-IV", secret, 32, iv);
        aes_ctx_t *aes = aes_ctr_init(key, iv);
        aes_ctr_encrypt(aes, nothing, nothing, 64); /* the first 64 bytes of the stream belong to the server */
        aes_ctr_encrypt(aes, signature + 4, signature + 4, 64);
        aes_ctr_destroy(aes);
        x25519_key_destroy(theirs);
        good = rtsp(fd, "POST /pair-verify", "application/octet-stream", signature, sizeof(signature))->code == 200;
    }
    x25519_key_destroy(own);
    ed25519_key_destroy(sign);
    return good;
}

/* Whether the sender of this connection may show something. RECORD changes nothing without a stream. */
static bool served(int fd) { return rtsp(fd, "RECORD rtsp://example.org/1", NULL, NULL, 0)->code == 200; }

/* ---- what is asked ---- */
static void the_right_code_opens(void) {
    start(FIXED_CODE);
    int fd = dial();
    CHECK(rtsp(fd, "GET /info", NULL, NULL, 0)->code == 200, "nobody can ask who the receiver is");
    CHECK(!served(fd), "a sender is served that has not paired");
    CHECK(rtsp(fd, "POST /pair-pin-start", NULL, NULL, 0)->code == 200 && !strcmp(shown, "4321"), "the screen shows '%s'", shown);
    int code = pair(fd, "4321");
    CHECK(code == 200, "the right code is answered with %d", code);
    CHECK(!served(fd), "a sender is served before it has proved its key");
    CHECK(verify(fd, false), "the key of a paired sender is not believed");
    CHECK(served(fd), "a paired sender is not served");
    close(fd);
    stop();
}

static void nobody_gets_in_without_the_code(void) {
    start(FIXED_CODE);
    int fd = dial();
    static const char *closed[] = { "SETUP rtsp://example.org/1", "POST /fp-setup", "SET_PARAMETER rtsp://example.org/1", "POST /feedback", "FLUSH rtsp://example.org/1", "POST /audioMode" };
    for (size_t i = 0; i < sizeof(closed) / sizeof(*closed); i++) {
        int code = rtsp(fd, closed[i], PLIST, "bplist00", 8)->code;
        CHECK(code == 470, "%s without a pairing is answered with %d", closed[i], code);
    }
    /* The pairing of old senders, that asks for no code. */
    unsigned char key[32] = { 1 };
    CHECK(rtsp(fd, "POST /pair-setup", "application/octet-stream", key, 32)->code == 200, "the pairing without a code is not answered");
    CHECK(!verify(fd, false) && !served(fd), "a sender is served that has paired without the code");
    close(fd);
    fd = dial();
    int code = http(fd, "POST /play", "text/parameters", "Content-Location: http://127.0.0.1/a.m3u8\r\n", 43)->code;
    CHECK(code == 403, "an address to play without a pairing is answered with %d", code);
    close(fd);
    /* One that has paired another day. */
    fd = dial();
    CHECK(verify(fd, true) && served(fd), "a sender is not served that the receiver knows");
    close(fd);
    stop();
}

/* A step of the pairing that comes without the one before it must neither open the receiver nor end it. */
static void no_step_can_be_left_out(void) {
    unsigned char salt[16], b[WIDE], zero[WIDE] = { 0 }, junk[20] = { 7 };
    int length = 0;
    start(FIXED_CODE);
    int fd = dial();
    CHECK(send_key(fd, zero) == 470, "the third step alone is taken");
    CHECK(rtsp(fd, "GET /info", NULL, NULL, 0)->code == 200, "the third step alone ends the server");
    close(fd);
    fd = dial();
    CHECK(first_step(fd, salt, b, &length) == 200, "the first step is refused");
    CHECK(send_key(fd, zero) == 470, "the third step is taken with a key of zeros, without a proof of the code");
    CHECK(!verify(fd, false) && !served(fd), "a sender is served that has never proved the code");
    close(fd);
    stop();

    start(FIXED_CODE);
    fd = dial();
    int code = rtsp_list(fd, "POST /pair-setup-pin", (item_t[]) { { "pk", junk, 20 }, { "proof", junk, 20 }, { NULL, NULL, 0 } })->code;
    CHECK(code == 470, "the second step alone is answered with %d", code);
    close(fd);
    /* A number that makes the common secret zero, whatever the code is. */
    fd = dial();
    first_step(fd, salt, b, &length);
    code = rtsp_list(fd, "POST /pair-setup-pin", (item_t[]) { { "pk", zero, WIDE }, { "proof", junk, 20 }, { NULL, NULL, 0 } })->code;
    CHECK(code == 470, "the number zero is answered with %d", code);
    CHECK(pair(fd, "4321") == 200, "the right code is refused after two that were none");
    close(fd);
    stop();
}

static void wrong_codes_lock_it(void) {
    static const int seconds[] = { 30, 60, 120, 240, 480, 900, 900 };
    start(FIXED_CODE);
    int fd = dial();
    for (size_t round = 0; round < sizeof(seconds) / sizeof(*seconds); round++) {
        for (int i = 0; i < 3; i++) {
            CHECK(!i || !locked_seconds, "it is locked after %d wrong codes", i);
            CHECK(pair(fd, "0000") == 470, "a wrong code is taken");
        }
        CHECK(locked_seconds == seconds[round], "lock %zu is for %d seconds, not for %d", round + 1, locked_seconds, seconds[round]);
        CHECK(pair(fd, "4321") == 470, "the right code opens it while it is locked");
        jump(seconds[round] - 2);
        CHECK(pair(fd, "4321") == 470, "the lock ends early");
        jump(4);
        locked_seconds = 0;
    }
    CHECK(pair(fd, "4321") == 200, "the right code is refused after the lock");
    for (int i = 0; i < 3; i++) pair(fd, "0000");
    CHECK(locked_seconds == 30, "the first lock after a pairing is for %d seconds", locked_seconds);
    close(fd);
    stop();
}

static void a_code_is_good_for_one_guess(void) {
    char first[8];
    start(0);
    int fd = dial();
    CHECK(pair(fd, "0000") == 470, "there is a code before one was shown");
    rtsp(fd, "POST /pair-pin-start", NULL, NULL, 0);
    snprintf(first, sizeof(first), "%s", shown);
    rtsp(fd, "POST /pair-pin-start", NULL, NULL, 0);
    CHECK(strlen(first) == 4 && !strcmp(first, shown), "the code on the screen changes from %s to %s while somebody types it", first, shown);
    char wrong[5] = { first[0] == '9' ? '0' : first[0] + 1, first[1], first[2], first[3] };
    CHECK(pair(fd, wrong) == 470, "a wrong code is taken");
    CHECK(pair(fd, first) == 470, "a code can be guessed twice");
    rtsp(fd, "POST /pair-pin-start", NULL, NULL, 0);
    CHECK(shown_count == 3 && pair(fd, shown) == 200, "a new code does not open it");
    rtsp(fd, "POST /pair-pin-start", NULL, NULL, 0);
    snprintf(first, sizeof(first), "%s", shown);
    jump(301);
    rtsp(fd, "POST /pair-pin-start", NULL, NULL, 0);
    CHECK(strcmp(first, shown), "a code is still good after five minutes"); /* the same one again: once in 9999 */
    close(fd);
    stop();
}

static void only_the_own_network(void) {
    start(-1);
    admit = false;
    int fd = dial();
    CHECK(rtsp(fd, "GET /info", NULL, NULL, 0)->code == 0, "somebody from outside gets an answer");
    close(fd);
    admit = true;
    fd = dial();
    CHECK(rtsp(fd, "GET /info", NULL, NULL, 0)->code == 200, "the server is gone after a refusal");
    close(fd);
    stop();
}

/* Whatever a device in the network sends, the receiver goes on. */
static void rubbish_ends_nothing(void) {
    static unsigned char noise[4096];
    unsigned char challenge[164] = { 'F', 'P', 'L', 'Y', 3 };
    start(-1);
    static const char *lines[] = { "POST /pair-setup", "POST /pair-verify", "POST /pair-setup-pin", "POST /fp-setup", "POST /audioMode", "POST /feedback", "GET /info",
        "SETUP rtsp://example.org/1", "SET_PARAMETER rtsp://example.org/1", "GET_PARAMETER rtsp://example.org/1", "RECORD rtsp://example.org/1", "FLUSH rtsp://example.org/1", "TEARDOWN rtsp://example.org/1", "OPTIONS *", "PUT /x" };
    static const char *types[] = { PLIST, "application/octet-stream", "text/parameters", "application/x-dmap-tagged", "image/jpeg" };
    static const int sizes[] = { 0, 1, 3, 4, 8, 16, 20, 32, 40, 68, 164, 1500 };
    static const char *starts[] = { "", "bplist00", "volume: ", "volume\r\n", "progress: 1/", "\1\0\0\0", "\0\0\0\0", "mper\0\0\xff\xff", "FPLY\3\1\1" };
    int asked = 0;
    srand(1226);
    int fd = -1;
    for (size_t l = 0; l < sizeof(lines) / sizeof(*lines); l++) for (size_t t = 0; t < sizeof(types) / sizeof(*types); t++)
        for (size_t s = 0; s < sizeof(sizes) / sizeof(*sizes); s++) for (size_t b = 0; b < sizeof(starts) / sizeof(*starts); b++) {
            for (int i = 0; i < sizes[s]; i++) noise[i] = (unsigned char) rand();
            size_t head = strlen(starts[b]);
            if (starts[b][0] == '\1' || !starts[b][0]) head = b ? 4 : 0;
            if (head > (size_t) sizes[s]) continue;
            memcpy(noise, starts[b], head);
            if (fd < 0) fd = dial();
            if (!rtsp(fd, lines[l], types[t], noise, sizes[s])->code) { close(fd); fd = -1; }
            asked++;
        }
    if (fd >= 0) close(fd);
    fd = dial();
    /* Every kind of answer that the challenge can ask for. There are four. */
    for (int mode = 0; mode < 256; mode++) {
        challenge[14] = (unsigned char) mode;
        int got = rtsp(fd, "POST /fp-setup", "application/octet-stream", challenge, 16)->length;
        CHECK(got == (mode < 4 ? 142 : 0), "the challenge %d gets %d bytes", mode, got);
    }
    /* Keys that are shorter than they have to be, and a stream without them. */
    for (int length = 1; length <= 72; length += 7) {
        rtsp_list(fd, "SETUP rtsp://example.org/1", (item_t[]) { { "ekey", noise, length }, { "eiv", noise, length < 16 ? length : 1 }, { NULL, NULL, 0 } });
        rtsp_list(fd, "POST /pair-setup-pin", (item_t[]) { { "epk", noise, length < 32 ? length : 1 }, { "authTag", noise, length < 16 ? length : 1 }, { NULL, NULL, 0 } });
        close(fd);
        fd = dial();
    }
    plist_t setup = plist_new_dict(), streams = plist_new_array(), stream = plist_new_dict();
    char *packed = NULL;
    uint32_t size = 0;
    plist_dict_set_item(stream, "type", plist_new_uint(110));
    plist_array_append_item(streams, stream);
    plist_array_append_item(streams, plist_new_dict());
    plist_array_append_item(streams, plist_new_string("x"));
    plist_dict_set_item(setup, "streams", streams);
    plist_to_bin(setup, &packed, &size);
    rtsp(fd, "SETUP rtsp://example.org/1", PLIST, packed, (int) size);
    plist_mem_free(packed);
    plist_free(setup);
    close(fd);

    static const char *places[] = { "POST /play", "POST /reverse", "POST /action", "POST /scrub?position=x", "POST /rate?value=", "POST /stop", "POST /fp-setup2", "POST /getProperty?x",
        "PUT /setProperty?x", "GET /server-info", "GET /playback-info", "GET /../master.m3u8" };
    for (size_t l = 0; l < sizeof(places) / sizeof(*places); l++) for (size_t t = 0; t < sizeof(types) / sizeof(*types); t++) for (size_t b = 0; b < sizeof(starts) / sizeof(*starts); b++) {
        for (int i = 0; i < 64; i++) noise[i] = (unsigned char) rand();
        memcpy(noise, starts[b], strlen(starts[b]));
        fd = dial();
        http(fd, places[l], types[t], noise, 64);
        close(fd);
        asked++;
    }
    fd = dial();
    CHECK(rtsp(fd, "GET /info", NULL, NULL, 0)->code == 200 && raop_is_serving(server), "the server is gone after %d requests", asked);
    close(fd);
    stop();
}

int main(void) {
    static const test_t tests[] = {
        { "the right code opens", the_right_code_opens }, { "nobody gets in without the code", nobody_gets_in_without_the_code }, { "no step can be left out", no_step_can_be_left_out },
        { "wrong codes lock it", wrong_codes_lock_it }, { "a code is good for one guess", a_code_is_good_for_one_guess }, { "only the own network", only_the_own_network },
        { "rubbish ends nothing", rubbish_ends_nothing } };
    return run_all(tests, sizeof(tests) / sizeof(*tests));
}
