/*
 * The log of Android for a test on this computer: it says nothing.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#ifndef LUMEN_TEST_ANDROID_LOG_H
#define LUMEN_TEST_ANDROID_LOG_H

enum { ANDROID_LOG_DEBUG = 3, ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR };

static inline int __android_log_print(int level, const char *tag, const char *text, ...) {
    (void) level; (void) tag; (void) text;
    return 0;
}

#endif
