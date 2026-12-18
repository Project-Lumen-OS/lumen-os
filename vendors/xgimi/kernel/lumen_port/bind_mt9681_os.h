/* SPDX-License-Identifier: GPL-2.0 */
/* bind_mt9681_os.h: the kernel headers of the MT9681 picture binding, or (LP_HOST) the stand-ins of its host test. */
#ifndef BIND_MT9681_OS_H
#define BIND_MT9681_OS_H
#ifndef LP_HOST
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/types.h>
#include <linux/kallsyms.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/sysfs.h>
#include <linux/kobject.h>
#include <linux/kthread.h>
#include <linux/freezer.h>
#include <linux/mutex.h>
#include <linux/suspend.h>
#include <linux/jiffies.h>
#include <linux/build_bug.h>
#else
#include "host_kernel.h"	/* test/: the host stand-ins */
#endif
#endif
