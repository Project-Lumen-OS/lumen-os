/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Host stand-in of the NDK's android/log.h for test/checkin_sim.sh (host_stubs.c prints to stderr). */
#ifndef LUMEN_HOST_ANDROID_LOG_H
#define LUMEN_HOST_ANDROID_LOG_H

enum { ANDROID_LOG_DEBUG = 3, ANDROID_LOG_INFO = 4, ANDROID_LOG_WARN = 5, ANDROID_LOG_ERROR = 6 };

int __android_log_print(int prio, const char *tag, const char *fmt, ...) __attribute__((format(printf, 3, 4)));

#endif
