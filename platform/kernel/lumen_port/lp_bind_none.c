// SPDX-License-Identifier: GPL-2.0
/*
 * lp_bind_none.c: the bindings of a hub built without any vendor binding (lumen_port_main.c): no vendor driver path is
 * bound, only the selftest stages of the core. Such a hub imports nothing but the kernel, so it loads on every stock
 * build of its kernel profile; a client registering a vendor stage gets -ENOENT.
 */
#include <linux/kobject.h>
#include "lumen_port_core.h"

int lp_bindings_init(void)
{
	return 0;
}

void lp_bindings_exit(void)
{
}

int lp_bindings_sysfs(struct kobject *dir)
{
	return 0;
}
