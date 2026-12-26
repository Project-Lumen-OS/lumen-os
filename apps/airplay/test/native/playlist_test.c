/*
 * The playlists that a sender gives for a video by its address (HLS): airplay_video.c of UxPlay with our patches. They are texts of somebody else, so some of them end
 * where nobody expects it. The sanitizer sees a read behind the end.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>

#include "check.h"
#include "raop.h" /* with airplay_video.h, which cannot be the first */

/* On the heap and not longer than it is, so that the byte behind it is nobody's. */
static char *text(const char *of, size_t length) {
    char *copy = malloc(length + 1);
    memcpy(copy, of, length);
    copy[length] = '\0';
    return copy;
}

#define MASTER "#EXTM3U\n#EXT-X-MEDIA:URI=\"mlhls://localhost/a/index.m3u8\",TYPE=AUDIO\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmlhls://localhost/b.m3u8\n"

static void the_addresses_of_a_master_playlist(void) {
    char **table = NULL;
    int count = 0;
    char *master = text(MASTER, strlen(MASTER));
    CHECK(create_media_uri_table("mlhls://localhost/", master, (int) strlen(master), &table, &count) == 0 && count == 2, "%d addresses", count);
    CHECK(count == 2 && !strcmp(table[0], "mlhls://localhost/a/index.m3u8") && !strcmp(table[1], "mlhls://localhost/b.m3u8"), "other addresses");
    for (int i = 0; i < count; i++) free(table[i]);
    free(table);
    char *local = adjust_master_playlist(master, (int) strlen(master), "mlhls://localhost/", "http://localhost:7000/");
    CHECK(strstr(local, "\"http://localhost:7000/a/index.m3u8\"") && strstr(local, "\nhttp://localhost:7000/b.m3u8\n") && !strstr(local, "mlhls"), "%s", local);
    free(local);
    /* The same text, broken off at every byte. */
    for (size_t length = 0; length < strlen(MASTER); length++) {
        char *part = text(MASTER, length);
        table = NULL;
        count = 0;
        create_media_uri_table("mlhls://localhost/", part, (int) length, &table, &count);
        for (int i = 0; i < count; i++) free(table[i]);
        free(table);
        free(part);
    }
    free(master);
}

#define CONDENSED "#EXTM3U\n#YT-EXT-CONDENSED-URL:BASE-URI=\"https://example.org/base\",PARAMS=\"begin,len\",PREFIX=\"s/\"\n" \
    "#EXTINF:5.5,\ns/0/5500\n#EXTINF:4.5,\ns/5500/4500\n#EXT-X-ENDLIST\n"

static void a_short_playlist_becomes_a_whole_one(void) {
    float duration = 0;
    bool end = false;
    char *list = text(CONDENSED, strlen(CONDENSED));
    int count = analyze_media_playlist(list, &duration, &end);
    CHECK(count == 2 && duration == 10.0f && end, "%d parts, %f seconds", count, duration);
    char *whole = adjust_yt_condensed_playlist(list, count);
    CHECK(whole && strstr(whole, "\nhttps://example.org/base/begin/0/len/5500\n") && strstr(whole, "\nhttps://example.org/base/begin/5500/len/4500\n"), "%s", whole ? whole : "nothing");
    free(whole);
    free(list);
    for (size_t length = 0; length < strlen(CONDENSED); length++) for (int parts = 0; parts < 4; parts++) {
        char *part = text(CONDENSED, length);
        analyze_media_playlist(part, &duration, &end);
        free(adjust_yt_condensed_playlist(part, parts));
        free(part);
    }
}

int main(void) {
    static const test_t tests[] = { { "the addresses of a master playlist", the_addresses_of_a_master_playlist }, { "a short playlist becomes a whole one", a_short_playlist_becomes_a_whole_one } };
    return run_all(tests, sizeof(tests) / sizeof(*tests));
}
