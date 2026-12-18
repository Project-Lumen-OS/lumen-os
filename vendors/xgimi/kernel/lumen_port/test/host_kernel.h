/* SPDX-License-Identifier: GPL-2.0 */
/*
 * host_kernel.h: the few kernel interfaces the MT9681 picture binding (bind_mt9681.c, bind_mt9681_pq.c) uses, as host
 * stand-ins for its host test (host_mt9681.c, LP_HOST). Time is the test's own jiffies (HZ = 1000); the worker thread,
 * the PM notifier list and sysfs are inert (the test calls the tick and the notifier itself).
 */
#ifndef HOST_KERNEL_H
#define HOST_KERNEL_H
#include <assert.h>
#include <errno.h>
#include <pthread.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>

typedef uint8_t u8;
typedef uint16_t u16;
typedef uint32_t u32;
typedef int32_t s32;
typedef uint64_t u64;
typedef int64_t s64;
typedef unsigned int uint;
typedef unsigned short umode_t;

#undef static_assert
#define static_assert(e, ...) _Static_assert(e, #e)
#define __packed __attribute__((packed))
#define READ_ONCE(x) (x)
#define GFP_KERNEL 0
#define kmalloc(n, f) malloc(n)
#define kzalloc(n, f) calloc(1, n)
#define kfree(p) free(p)
#define min_t(t, a, b) ((t)(a) < (t)(b) ? (t)(a) : (t)(b))
#define clamp(v, lo, hi) ((v) < (lo) ? (lo) : (v) > (hi) ? (hi) : (v))
#define module_param(n, t, p)
#define MODULE_SOFTDEP(x)

extern int host_verbose;
#define pr_info(...) do { if (host_verbose) fprintf(stderr, __VA_ARGS__); } while (0)
#define pr_warn(...) do { if (host_verbose) fprintf(stderr, __VA_ARGS__); } while (0)

#define KSYM_SYMBOL_LEN 128
static inline int sprint_symbol(char *buf, unsigned long a) { return snprintf(buf, KSYM_SYMBOL_LEN, "0x%lx", a); }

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

struct mutex { pthread_mutex_t m; };
#define DEFINE_MUTEX(n) struct mutex n = { PTHREAD_MUTEX_INITIALIZER }
#define mutex_lock(x) pthread_mutex_lock(&(x)->m)
#define mutex_unlock(x) pthread_mutex_unlock(&(x)->m)

extern unsigned long jiffies;
#define msecs_to_jiffies(ms) ((unsigned long)(ms))
#define jiffies_to_msecs(j) ((unsigned int)(j))
#define time_before(a, b) ((long)((a) - (b)) < 0)
#define time_after_eq(a, b) ((long)((a) - (b)) >= 0)

struct task_struct { int dummy; };
extern struct task_struct host_task;
#define kthread_run(fn, data, name) ((void)(fn), &host_task)
static inline int kthread_stop(struct task_struct *t) { return 0; }
#define kthread_should_stop() 1
#define set_freezable()
#define try_to_freeze()
#define schedule_timeout_interruptible(t) ((void)(t))
#define IS_ERR(p) ((p) == NULL)
#define PTR_ERR(p) (-ENOMEM)

struct notifier_block { int (*notifier_call)(struct notifier_block *nb, unsigned long ev, void *data); };
#define NOTIFY_OK 0x0001
#define PM_HIBERNATION_PREPARE 0x0001
#define PM_POST_HIBERNATION 0x0002
#define PM_SUSPEND_PREPARE 0x0003
#define PM_POST_SUSPEND 0x0004
static inline int register_pm_notifier(struct notifier_block *nb) { return 0; }
static inline int unregister_pm_notifier(struct notifier_block *nb) { return 0; }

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
extern struct kobject host_kobj;
static inline struct kobject *kobject_create_and_add(const char *n, struct kobject *p) { return &host_kobj; }
static inline void kobject_put(struct kobject *k) { }
static inline int sysfs_create_group(struct kobject *k, const struct attribute_group *g) { return 0; }

#endif
