// SPDX-License-Identifier: GPL-2.0
/*
 * host_chain.c: host test of the hub's registry and chain (lumen_port_core.c built with LP_HOST): API and stage gates,
 * call order (priority, install order, registration), the chain on on/off and blob stages, faults, a module being
 * unloaded, the limits, and unregister waiting for a running call. test/run.sh builds and runs it.
 */
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <pthread.h>
#include "lp_os.h"
#include "lumen_port_core.h"

static int fails;
#define CHECK(c, msg) do { if (c) printf("ok   %s\n", msg); else { printf("FAIL %s\n", msg); fails++; } } while (0)
/* a step the following checks depend on: stop at once when it fails */
#define MUST(c) do { if (!(c)) { printf("FAIL setup: %s (line %d)\n", #c, __LINE__); return 1; } } while (0)

static char trace[256];
static void tr(const char *s) { strncat(trace, s, sizeof(trace) - strlen(trace) - 1); }

static struct lp_host_mod ma = { "lumen_a" }, mb = { "lumen_b" }, mc = { "lumen_c" }, md = { "lumen_d" };

/* bool handlers */
static int set_on(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ tr(p); tr(in->num ? "1" : "0"); tr(" "); out->num = 1; return LUMEN_PORT_SET; }
static int set_off(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ tr(p); tr(in->num ? "1" : "0"); tr(" "); out->num = 0; return LUMEN_PORT_SET; }
static int pass_scribble(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ tr(p); tr(in->num ? "1" : "0"); tr(" "); out->num = 1; return LUMEN_PORT_PASS; }	/* PASS: out ignored */
static int bad_value(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ tr(p); tr(" "); out->num = 7; return LUMEN_PORT_SET; }
static int err(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ tr(p); tr(" "); return -5; }
static int seen_flags, seen_info, seen_run;
static int ctx_probe(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ seen_flags = c->flags; seen_info = c->info ? *(const int *)c->info : -1; seen_run = (int)c->run; return LUMEN_PORT_PASS; }
/* blob handlers: append own tag at the first zero byte after byte 0 */
static int add_tag(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{
	unsigned char *d = out->data; int i;
	if (memcmp(in->data, out->data, in->size)) { tr("notcopy "); return -1; }	/* out starts as a copy of in */
	for (i = 0; i < 16 && d[i]; i++) ;
	if (i < 16) d[i] = *(const char *)p;
	return LUMEN_PORT_SET;
}
static int shrink(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ tr(p); tr(" "); out->size = 8; return LUMEN_PORT_SET; }	/* a fixed-size stage: a short value is a fault */
static int foreign_buf(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ static unsigned char other[16]; tr(p); tr(" "); out->data = other; return LUMEN_PORT_SET; }
static volatile int slow_in;
static int slow_pass(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{ slow_in = 1; usleep(300000); tr("slowdone "); return LUMEN_PORT_PASS; }

#define HB(st, pr, f, pv, own) { .abi = LUMEN_PORT_ABI, .size = sizeof(struct lumen_port_handler), .stage = st, \
	.priority = pr, .fn = f, .priv = (void *)(pv), .owner = own, .name = pv }

static int run_bool(int stock)
{
	struct lumen_port_value s = { .kind = LP_BOOL, .num = stock }, o = { .kind = LP_BOOL };
	int r;
	trace[0] = 0;
	r = lp_core_run(LP_STAGE_SELFTEST_BOOL, 0, NULL, &s, &o);
	return r < 0 ? r : (int)(o.num * 10 + r);	/* value*10 + changed */
}

static void *bg_run(void *x) { run_bool(0); return NULL; }

int main(void)
{
	struct lumen_port_reg *r1, *r2, *r3, *r4, *r5, *rx;
	struct lumen_port_handler h;
	char buf[4096];
	unsigned int size = 0;
	int v;

	MUST(lp_core_init() == 0);

	/* API and stage gates */
	h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 0, set_on, "x", &ma);
	h.abi = (2 << 16);
	CHECK(lumen_port_v1_register(&h, &rx) == -EPROTO && rx == NULL, "other major refused (-EPROTO)");
	h.abi = (1 << 16) | (LUMEN_PORT_API_MINOR + 1);
	CHECK(lumen_port_v1_register(&h, &rx) == -EPROTO, "newer minor refused (-EPROTO)");
	h.abi = LUMEN_PORT_ABI; h.size = 8;
	CHECK(lumen_port_v1_register(&h, &rx) == -EPROTO, "short handler struct refused");
	h.size = sizeof(h); h.fn = NULL;
	CHECK(lumen_port_v1_register(&h, &rx) == -EINVAL, "handler without a function refused (-EINVAL)");
	CHECK(lumen_port_v1_register(NULL, &rx) == -EINVAL, "no handler refused (-EINVAL)");
	h = (struct lumen_port_handler)HB(LP_STAGE_PQ_TMO_LUT, 0, set_on, "x", &ma);
	CHECK(lumen_port_v1_register(&h, &rx) == -ENOENT, "stage not bound by this hub refused (-ENOENT)");
	h.stage = "no.such";
	CHECK(lumen_port_v1_register(&h, &rx) == -ENOENT, "unknown stage refused");
	CHECK(lumen_port_v1_stage_kind(LP_STAGE_SELFTEST_BLOB, &size) == LP_BLOB && size == 16, "stage_kind: blob and its size");
	CHECK(lumen_port_v1_stage_kind(LP_STAGE_SELFTEST_BOOL, NULL) == LP_BOOL, "stage_kind: on/off stage");
	CHECK(!lumen_port_v1_stage_kind(LP_STAGE_DISP_3D, NULL) && !lumen_port_v1_stage_kind("no.such", NULL),
	      "stage_kind: 0 for an unbound or unknown stage");
	CHECK(lp_core_bind("no.such") == -ENOENT, "a binding cannot bind an unknown stage");

	/* bad runs */
	{
		struct lumen_port_value s = { .kind = LP_BOOL }, o = { .kind = LP_BLOB };
		CHECK(lp_core_run(LP_STAGE_SELFTEST_BOOL, 0, NULL, &s, &o) == -EINVAL, "run with a result of another kind refused");
		o.kind = LP_BOOL;
		CHECK(lp_core_run(LP_STAGE_DISP_3D, 0, NULL, &s, &o) == -ENOENT, "run of an unbound stage refused");
		CHECK(lp_core_run(LP_STAGE_SELFTEST_BOOL, 0, NULL, NULL, &o) == -EINVAL, "run without a stock value refused");
	}

	/* no handler: stock untouched */
	CHECK(run_bool(0) == 0, "no handler: changed=0, value stock");
	CHECK(run_bool(1) == 10, "no handler: stock on stays on, changed=0");

	/* order: priority, then install order, then registration */
	lp_core_set_install_order("lumen_b", 1);
	lp_core_set_install_order("lumen_a", 7);
	lp_core_set_install_order("lumen_a", 2);	/* a second write replaces the number */
	lp_core_show_order(buf, sizeof(buf));
	CHECK(!strcmp(buf, "lumen_b=1\nlumen_a=2\n"), "install order table: one row per module, the last number wins");
	CHECK(lp_core_set_install_order("", 1) == -EINVAL, "install order of an empty name refused");
	h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 10, set_on, "A", &ma);
	MUST(lumen_port_v1_register(&h, &r1) == 0);
	h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 10, set_off, "B", &mb);
	MUST(lumen_port_v1_register(&h, &r2) == 0);
	h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 5, pass_scribble, "C", &mc);
	MUST(lumen_port_v1_register(&h, &r3) == 0);
	h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 10, set_off, "D", &md);	/* no install order */
	MUST(lumen_port_v1_register(&h, &r4) == 0);
	h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 10, set_on, "A", &ma);
	CHECK(lumen_port_v1_register(&h, &rx) == -EEXIST, "same handler twice refused");
	v = run_bool(0);
	CHECK(!strcmp(trace, "C0 B0 A0 D1 "), "order C(prio 5), B(install 1), A(install 2), D(no install order); each sees the previous result");
	printf("     trace: %s\n", trace);
	CHECK(v == 0, "final off equals stock off: changed=0 (vendor path left alone)");
	lumen_port_v1_unregister(r4);
	v = run_bool(0);
	CHECK(!strcmp(trace, "C0 B0 A0 ") && v == 11, "without D: final on, changed=1");

	/* same priority, no install order: registration order */
	{
		struct lumen_port_reg *q1, *q2;
		static struct lp_host_mod m1 = { "lumen_q1" }, m2 = { "lumen_q2" };
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 50, set_on, "Q", &m2);
		MUST(lumen_port_v1_register(&h, &q1) == 0);
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 50, set_off, "R", &m1);
		MUST(lumen_port_v1_register(&h, &q2) == 0);
		run_bool(0);
		CHECK(!strcmp(trace, "C0 B0 A0 Q1 R1 "), "equal priority and no install order: the earlier registration first");
		lumen_port_v1_unregister(q1);
		lumen_port_v1_unregister(q2);
	}

	/* on/off chain: stock on */
	v = run_bool(1);
	CHECK(!strcmp(trace, "C1 B1 A0 ") && v == 10, "stock on: B turns off, A sees off and turns on; equals stock: changed=0");

	/* the context a handler sees */
	{
		struct lumen_port_value s = { .kind = LP_BOOL }, o = { .kind = LP_BOOL };
		struct lumen_port_reg *rp;
		int info = 42;
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 99, ctx_probe, "P", &mc);
		MUST(lumen_port_v1_register(&h, &rp) == 0);
		trace[0] = 0;
		lp_core_run(LP_STAGE_SELFTEST_BOOL, 5, &info, &s, &o);
		CHECK(seen_flags == 5 && seen_info == 42 && seen_run > 0, "a handler gets the run's flags, facts and counter");
		lumen_port_v1_unregister(rp);
	}

	/* a going module is skipped */
	mb.going = 1;
	v = run_bool(0);
	CHECK(!strcmp(trace, "C0 A0 "), "handler of a module being unloaded is skipped");
	mb.going = 0;
	CHECK(ma.refs == 0 && mb.refs == 0 && mc.refs == 0, "module pins released after every call");

	/* faults: invalid SET and errors are PASS, three in a row = skipped */
	h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 1, bad_value, "E", &md);
	MUST(lumen_port_v1_register(&h, &r4) == 0);
	h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 2, err, "F", &md);
	MUST(lumen_port_v1_register(&h, &r5) == 0);
	v = run_bool(0);
	CHECK(!strcmp(trace, "E F C0 B0 A0 ") && v == 11, "invalid value and error count as PASS, chain goes on");
	run_bool(0);
	lp_core_show_stages(buf, sizeof(buf));
	CHECK(!strstr(buf, "skipped"), "two faults in a row: still called");
	v = run_bool(0);
	CHECK(!strcmp(trace, "E F C0 B0 A0 "), "third fault in a row: called once more");
	v = run_bool(0);
	CHECK(!strcmp(trace, "C0 B0 A0 ") && v == 11, "after 3 faults in a row the handler is skipped");
	lp_core_show_stages(buf, sizeof(buf));
	CHECK(strstr(buf, "lumen_d/E priority=1") && strstr(buf, "skipped") && strstr(buf, "faults=3"),
	      "stages view lists call order, faults and skipped handlers");
	CHECK(strstr(buf, "selftest.bool kind=1 size=0 bound=1") != NULL, "stages view: kind, size, bound");
	lumen_port_v1_unregister(r4);
	lumen_port_v1_unregister(r5);

	/* the limit of handlers per stage */
	{
		struct lumen_port_reg *many[LUMEN_PORT_MAX_HANDLERS];
		struct lp_host_mod mods[LUMEN_PORT_MAX_HANDLERS];
		int k, n = 0, full;
		for (k = 0; k < LUMEN_PORT_MAX_HANDLERS; k++) {
			mods[k] = (struct lp_host_mod){ "lumen_n" };
			h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BLOB, 0, add_tag, "n", &mods[k]);
			if (lumen_port_v1_register(&h, &many[k]) == 0)
				n++;
		}
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BLOB, 0, add_tag, "o", &ma);
		full = lumen_port_v1_register(&h, &rx);
		CHECK(n == LUMEN_PORT_MAX_HANDLERS && full == -ENOSPC, "a full stage refuses one more handler (-ENOSPC)");
		for (k = 0; k < n; k++)
			lumen_port_v1_unregister(many[k]);
	}

	/* blob chain */
	{
		unsigned char stock[16] = { 0 }, res[16];
		struct lumen_port_value s = { .kind = LP_BLOB, .size = 16, .data = stock }, o = { .kind = LP_BLOB, .data = res };
		struct lumen_port_reg *b1, *b2, *b3, *b4;
		int c;
		stock[0] = 'S';
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BLOB, 20, add_tag, "y", &ma);
		MUST(lumen_port_v1_register(&h, &b1) == 0);
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BLOB, 10, add_tag, "x", &mb);
		MUST(lumen_port_v1_register(&h, &b2) == 0);
		c = lp_core_run(LP_STAGE_SELFTEST_BLOB, 0, NULL, &s, &o);
		CHECK(c == 1 && !memcmp(res, "Sxy", 4) && o.size == 16, "blob chain: x then y, each appends to the previous result");
		CHECK(stock[1] == 0, "stock buffer never written");
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BLOB, 15, shrink, "s", &mc);
		MUST(lumen_port_v1_register(&h, &b3) == 0);
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BLOB, 16, foreign_buf, "f", &mc);
		MUST(lumen_port_v1_register(&h, &b4) == 0);
		trace[0] = 0;
		memset(res, 0, sizeof(res));
		c = lp_core_run(LP_STAGE_SELFTEST_BLOB, 0, NULL, &s, &o);
		CHECK(c == 1 && !memcmp(res, "Sxy", 4) && o.size == 16 && !strcmp(trace, "s f "),
		      "a short value on a fixed-size stage and a value in a foreign buffer are faults, the chain goes on");
		lp_core_show_stages(buf, sizeof(buf));
		{
			char *l3 = strstr(buf, "lumen_c/s "), *l4 = strstr(buf, "lumen_c/f ");
			CHECK(l3 && l4 && !strncmp(strstr(l3, "sets="), "sets=0 faults=1", 15) &&
			      !strncmp(strstr(l4, "sets="), "sets=0 faults=1", 15), "both counted as faults, neither as a set");
		}
		lumen_port_v1_unregister(b3);
		lumen_port_v1_unregister(b4);
		lumen_port_v1_unregister(b1);
		lumen_port_v1_unregister(b2);
		c = lp_core_run(LP_STAGE_SELFTEST_BLOB, 0, NULL, &s, &o);
		CHECK(c == 0 && !memcmp(res, stock, 16), "blob stage without handlers: the stock value, changed=0");
	}

	/* unregister waits for a running chain */
	{
		pthread_t t; struct lumen_port_reg *rs;
		int k;
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 0, slow_pass, "S", &md);
		MUST(lumen_port_v1_register(&h, &rs) == 0);
		slow_in = 0;
		pthread_create(&t, NULL, bg_run, NULL);
		for (k = 0; k < 5000 && !slow_in; k++)	/* until the call is inside the handler (at most 5 s) */
			usleep(1000);
		lumen_port_v1_unregister(rs);	/* must block until slow_pass returned */
		CHECK(slow_in && strstr(trace, "slowdone") != NULL, "unregister returned only after the running call finished");
		pthread_join(t, NULL);
	}

	/* the handlers of one stage and their generation (a binding works only while its stage has a handler) */
	{
		unsigned long long g0 = 0, g1 = 0, g2 = 0, g3 = 0;
		struct lumen_port_reg *rg;
		int n0 = lp_core_stage_handlers(LP_STAGE_SELFTEST_BOOL, &g0);
		h = (struct lumen_port_handler)HB(LP_STAGE_SELFTEST_BOOL, 7, set_on, "G", &md);
		MUST(lumen_port_v1_register(&h, &rg) == 0);
		CHECK(lp_core_stage_handlers(LP_STAGE_SELFTEST_BOOL, &g1) == n0 + 1 && g1 != g0, "stage handlers: one more, generation changed");
		CHECK(lp_core_stage_handlers(LP_STAGE_SELFTEST_BOOL, &g2) == n0 + 1 && g2 == g1, "stage handlers: the same set, the same generation");
		CHECK(lp_core_stage_handlers(LP_STAGE_SELFTEST_BLOB, NULL) == 0, "stage handlers: counted per stage");
		lumen_port_v1_unregister(rg);
		CHECK(lp_core_stage_handlers(LP_STAGE_SELFTEST_BOOL, &g3) == n0 && g3 != g1 && g3 != g0, "stage handlers: unregister changes count and generation");
		CHECK(lp_core_stage_handlers("no.such", NULL) == -ENOENT, "stage handlers: unknown stage -ENOENT");
	}

	lumen_port_v1_unregister(r1);
	lumen_port_v1_unregister(r2);
	lumen_port_v1_unregister(r3);
	lumen_port_v1_unregister(NULL);
	CHECK(lp_core_handlers() == 0, "all handlers gone");
	lp_core_exit();
	CHECK(!lumen_port_v1_stage_kind(LP_STAGE_SELFTEST_BOOL, NULL), "after exit no stage is bound");
	printf("%s: %d failed\n", fails ? "FAIL" : "PASS", fails);
	return fails != 0;
}
