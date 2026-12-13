/* SPDX-License-Identifier: GPL-2.0 */
/*
 * client_shim.h: the kernel interfaces Lumen HDR's hub client (../lumen_hdr_main.c) uses, as host stand-ins for its
 * host test (client_host.c, client_test.sh makes every <linux/...> header it includes point here). Time is the test's
 * own jiffies (HZ = 1000); sysfs is inert (the test calls the attribute functions itself); registering on the hub keeps
 * the handler for the test (the test plays the hub's picture binding).
 */
#ifndef CLIENT_SHIM_H
#define CLIENT_SHIM_H
#include <errno.h>
#include <pthread.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/types.h>

typedef uint8_t u8;
typedef uint16_t u16;
typedef uint32_t u32;
typedef int32_t s32;
typedef uint64_t u64;
typedef int64_t s64;
typedef unsigned short umode_t;

#undef static_assert
#define static_assert(e, ...) _Static_assert(e, #e)
#define clamp(v, lo, hi) ((v) < (lo) ? (lo) : (v) > (hi) ? (hi) : (v))
#define max(a, b) ((a) > (b) ? (a) : (b))
#define __init
#define __exit
#define THIS_MODULE ((void *)0)
#define module_param(n, t, p)
#define module_init(f)
#define module_exit(f)
#define MODULE_INFO(k, v)
#define MODULE_SOFTDEP(x)
#define MODULE_LICENSE(x)
#define MODULE_DESCRIPTION(x)

extern int host_verbose;
#define pr_info(...) do { if (host_verbose) fprintf(stderr, __VA_ARGS__); } while (0)

struct mutex { pthread_mutex_t m; };
#define DEFINE_MUTEX(n) struct mutex n = { PTHREAD_MUTEX_INITIALIZER }
#define mutex_lock(x) pthread_mutex_lock(&(x)->m)
#define mutex_unlock(x) pthread_mutex_unlock(&(x)->m)

extern unsigned long jiffies;
#define msecs_to_jiffies(ms) ((unsigned long)(ms))
#define time_after_eq(a, b) ((long)((a) - (b)) >= 0)

static inline int sysfs_emit_at(char *buf, int at, const char *fmt, ...)
{
	va_list ap;
	int n;

	if (at < 0 || at >= 4096)
		return 0;
	va_start(ap, fmt);
	n = vsnprintf(buf + at, 4096 - at, fmt, ap);
	va_end(ap);
	return n < 4096 - at ? n : 4095 - at;
}

struct kobject { int dummy; };
struct attribute { const char *name; umode_t mode; };
struct kobj_attribute {
	struct attribute attr;
	ssize_t (*show)(struct kobject *k, struct kobj_attribute *a, char *buf);
	ssize_t (*store)(struct kobject *k, struct kobj_attribute *a, const char *buf, size_t n);
};
struct attribute_group { struct attribute **attrs; };
#define __ATTR(n, m, s, st) { .attr = { .name = #n, .mode = m }, .show = s, .store = st }
#define __ATTR_RO(n) { .attr = { .name = #n, .mode = 0444 }, .show = n##_show }
extern struct kobject *kernel_kobj;
extern struct kobject host_kobj;
static inline struct kobject *kobject_create_and_add(const char *n, struct kobject *p) { return &host_kobj; }
static inline void kobject_put(struct kobject *k) { }
static inline int sysfs_create_group(struct kobject *k, const struct attribute_group *g) { return 0; }

#endif
