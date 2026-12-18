/* SPDX-License-Identifier: GPL-2.0 */
/* lumen_port_core.h: hub-internal interface between the registry/chain (core), the module glue and the bindings. */
#ifndef LUMEN_PORT_CORE_H
#define LUMEN_PORT_CORE_H
#include "lumen_port.h"

struct lp_stage;

/* binding side: called once by a binding's init for each vendor path it owns on this kernel + driver set */
int lp_core_bind(const char *stage);
/*
 * run the chain of one stage. stock = the value the vendor path would use without Lumen; result (same kind, blob
 * buffer of the stage's size) gets the final value. Returns 1 when the final value differs from stock (the binding
 * then hands it to the vendor path), 0 when every handler passed or none is registered (leave the stock path alone),
 * <0 on a bad call. Never call register/unregister from inside a handler.
 */
int lp_core_run(const char *stage, unsigned int flags, const void *info,
		const struct lumen_port_value *stock, struct lumen_port_value *result);

/* install order of a client module (Core writes it through sysfs before loading clients); 0 = unknown */
int lp_core_set_install_order(const char *module, unsigned int order);

/* text views (sysfs): stages with their handlers in call order, the install order table */
int lp_core_show_stages(char *buf, int len);
int lp_core_show_order(char *buf, int len);

int lp_core_init(void);
void lp_core_exit(void);
int lp_core_handlers(void);
/*
 * binding side: the number of handlers a stage has now (-ENOENT: no such stage) and, in *gen, a counter that changes
 * with every register and unregister of the stage (a binding resets its own refusals when the handler set changes)
 */
int lp_core_stage_handlers(const char *stage, unsigned long long *gen);

#endif
