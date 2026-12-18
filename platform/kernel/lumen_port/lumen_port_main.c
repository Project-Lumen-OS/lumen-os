// SPDX-License-Identifier: GPL-2.0
/*
 * lumen_port_main.c: module glue of the Lumen kernel hub (lumen_port.ko): the exports of API v1, sysfs, the bindings.
 *
 * /sys/kernel/lumen_port/
 *   api            "1.0"
 *   stages         every stage: kind, size, bound here, runs, and its handlers in call order (what Core shows)
 *   install_order  write "module=N" (one per write) before loading clients: ties of priority go by N; read: table
 *   selftest       write "bool" or "blob": one chain run of a selftest stage (no vendor path); result in
 *   selftest_result
 *
 * Bindings (the only code that touches a vendor driver path) are objects of the profile's build: a binding object
 * defines lp_bindings_init / lp_bindings_exit and calls lp_core_bind() for each stage it owns, and lp_bindings_sysfs
 * adds its own read-only views under /sys/kernel/lumen_port; a hub built without one takes lp_bind_none.c and binds
 * only the selftest stages.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kobject.h>
#include <linux/sysfs.h>
#include <linux/string.h>
#include "lumen_port_core.h"
#include "lp_os.h"

int lp_bindings_init(void);
void lp_bindings_exit(void);
int lp_bindings_sysfs(struct kobject *dir);

#ifdef EXPORT_SYMBOL_NS_GPL
EXPORT_SYMBOL_NS_GPL(lumen_port_v1_register, LUMEN_PORT);
EXPORT_SYMBOL_NS_GPL(lumen_port_v1_unregister, LUMEN_PORT);
EXPORT_SYMBOL_NS_GPL(lumen_port_v1_stage_kind, LUMEN_PORT);
#else
EXPORT_SYMBOL_GPL(lumen_port_v1_register);
EXPORT_SYMBOL_GPL(lumen_port_v1_unregister);
EXPORT_SYMBOL_GPL(lumen_port_v1_stage_kind);
#endif

static struct kobject *lp_kobj;
static char selftest_res[128];

static ssize_t api_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	return scnprintf(buf, PAGE_SIZE, "%d.%d\n", LUMEN_PORT_API, LUMEN_PORT_API_MINOR);
}

static ssize_t stages_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	return lp_core_show_stages(buf, PAGE_SIZE);
}

static ssize_t install_order_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	return lp_core_show_order(buf, PAGE_SIZE);
}

static ssize_t install_order_store(struct kobject *k, struct kobj_attribute *a, const char *buf, size_t n)
{
	char name[56];
	unsigned int order;
	int r;

	if (sscanf(buf, "%55[^=]=%u", name, &order) != 2)
		return -EINVAL;
	r = lp_core_set_install_order(strim(name), order);
	return r ? r : n;
}

static ssize_t selftest_store(struct kobject *k, struct kobj_attribute *a, const char *buf, size_t n)
{
	unsigned char stock[16], res[16];
	struct lumen_port_value s = { 0 }, o = { 0 };
	int i, r;

	if (sysfs_streq(buf, "bool")) {
		s.kind = o.kind = LP_BOOL;
		r = lp_core_run(LP_STAGE_SELFTEST_BOOL, 0, NULL, &s, &o);
		scnprintf(selftest_res, sizeof(selftest_res), "bool changed=%d value=%lld\n", r, o.num);
	} else if (sysfs_streq(buf, "blob")) {
		for (i = 0; i < 16; i++)
			stock[i] = i;
		s.kind = o.kind = LP_BLOB;
		s.size = 16;
		s.data = stock;
		o.data = res;
		r = lp_core_run(LP_STAGE_SELFTEST_BLOB, 0, NULL, &s, &o);
		scnprintf(selftest_res, sizeof(selftest_res), "blob changed=%d size=%u %*phN\n", r, o.size, 16, res);
	} else {
		return -EINVAL;
	}
	return n;
}

static ssize_t selftest_result_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	return scnprintf(buf, PAGE_SIZE, "%s", selftest_res);
}

static struct kobj_attribute a_api = __ATTR_RO(api);
static struct kobj_attribute a_stages = __ATTR_RO(stages);
static struct kobj_attribute a_order = __ATTR_RW(install_order);
static struct kobj_attribute a_selftest = __ATTR_WO(selftest);
static struct kobj_attribute a_selftest_result = __ATTR_RO(selftest_result);
static struct attribute *lp_attrs[] = {
	&a_api.attr, &a_stages.attr, &a_order.attr, &a_selftest.attr, &a_selftest_result.attr, NULL,
};
static const struct attribute_group lp_group = { .attrs = lp_attrs };

static int __init lumen_port_init(void)
{
	int r = lp_core_init();

	if (r)
		return r;
	r = lp_bindings_init();
	if (r) {
		lp_core_exit();
		return r;
	}
	lp_kobj = kobject_create_and_add("lumen_port", kernel_kobj);
	if (!lp_kobj || sysfs_create_group(lp_kobj, &lp_group) || lp_bindings_sysfs(lp_kobj)) {
		kobject_put(lp_kobj);
		lp_bindings_exit();
		lp_core_exit();
		return -ENOMEM;
	}
	pr_info("lumen_port: hub API %d.%d loaded\n", LUMEN_PORT_API, LUMEN_PORT_API_MINOR);
	return 0;
}

static void __exit lumen_port_exit(void)
{
	/* the kernel unloads the hub only when no client module (an importer of lumen_port_v1_*) is loaded */
	kobject_put(lp_kobj);
	lp_bindings_exit();
	lp_core_exit();
	pr_info("lumen_port: unloaded\n");
}

module_init(lumen_port_init);
module_exit(lumen_port_exit);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Lumen kernel hub: the one place that binds vendor driver paths; feature modules chain on stages");
