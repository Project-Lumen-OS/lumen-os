/* SPDX-License-Identifier: GPL-2.0 */
/* lp_os.h: the few primitives lumen_port_core.c needs, mapped to the kernel or (LP_HOST) to a host test build. */
#ifndef LP_OS_H
#define LP_OS_H

#ifndef LP_HOST
#include <linux/kernel.h>
#include <linux/module.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/rwsem.h>
#include <linux/mutex.h>
#include <linux/errno.h>
typedef struct rw_semaphore lp_rw_t;
typedef struct mutex lp_mutex_t;
#define lp_rw_init(x)		init_rwsem(x)
#define lp_rw_read(x)		down_read(x)
#define lp_rw_read_end(x)	up_read(x)
#define lp_rw_write(x)		down_write(x)
#define lp_rw_write_end(x)	up_write(x)
#define lp_mutex_init(x)	mutex_init(x)
#define lp_lock(x)		mutex_lock(x)
#define lp_unlock(x)		mutex_unlock(x)
#define lp_zalloc(n)		kzalloc(n, GFP_KERNEL)
#define lp_free(p)		kfree(p)
#define lp_log(fmt, ...)	pr_info("lumen_port: " fmt "\n", ##__VA_ARGS__)
/* pin the client module for the length of one call; fails while it is being unloaded */
static inline int lp_get(void *owner) { return owner ? try_module_get((struct module *)owner) : 1; }
static inline void lp_put(void *owner) { if (owner) module_put((struct module *)owner); }
static inline const char *lp_owner_name(void *owner) { return owner ? ((struct module *)owner)->name : "?"; }
#else
#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
typedef pthread_rwlock_t lp_rw_t;
typedef pthread_mutex_t lp_mutex_t;
#define lp_rw_init(x)		pthread_rwlock_init(x, NULL)
#define lp_rw_read(x)		pthread_rwlock_rdlock(x)
#define lp_rw_read_end(x)	pthread_rwlock_unlock(x)
#define lp_rw_write(x)		pthread_rwlock_wrlock(x)
#define lp_rw_write_end(x)	pthread_rwlock_unlock(x)
#define lp_mutex_init(x)	pthread_mutex_init(x, NULL)
#define lp_lock(x)		pthread_mutex_lock(x)
#define lp_unlock(x)		pthread_mutex_unlock(x)
#define lp_zalloc(n)		calloc(1, n)
#define lp_free(p)		free(p)
#define lp_log(fmt, ...)	fprintf(stderr, "lumen_port: " fmt "\n", ##__VA_ARGS__)
/* host: an owner is a struct lp_host_mod (name + going flag + refs) */
struct lp_host_mod { const char *name; int going; int refs; };
static inline int lp_get(void *o) { struct lp_host_mod *m = o; if (!m) return 1; if (m->going) return 0; m->refs++; return 1; }
static inline void lp_put(void *o) { struct lp_host_mod *m = o; if (m) m->refs--; }
static inline const char *lp_owner_name(void *o) { return o ? ((struct lp_host_mod *)o)->name : "?"; }
#endif

#endif
