// SPDX-License-Identifier: GPL-2.0
/*
 * lumen_port_core.c: stage registry and chain of the Lumen kernel hub. No vendor code here (bindings own the vendor
 * paths); builds in the kernel (lumen_port.ko) and on a host (LP_HOST, test/host_chain.c).
 *
 * Locking: one rw lock over every stage's handler list. A chain run holds it for reading for the whole run, so
 * unregister (write) returns only when no call of the removed handler is running and none can start. Runs of one
 * stage are serialised by the stage's run_lock (the chain buffers are per stage). Each call also pins the client
 * module (lp_get): a module that is going away is skipped. Client modules import the hub's symbols, so the kernel
 * keeps the hub loaded while any client is loaded.
 */
#include "lp_os.h"
#include "lumen_port_core.h"

struct lp_stage {
	const char *name;
	unsigned int kind;
	unsigned int size;	/* LP_BLOB: buffer size */
	int fixed;		/* LP_BLOB: a SET must keep the full size (else it may shrink, e.g. drop a CEC frame) */
	int bound;		/* a binding of this hub owns the vendor path */
	unsigned long long runs;
	unsigned long long gen;	/* changes of the handler set (register, unregister) */
	int n;
	struct lumen_port_reg *r[LUMEN_PORT_MAX_HANDLERS];
	lp_mutex_t run_lock;
	unsigned char *buf[2];
};

struct lumen_port_reg {
	struct lumen_port_handler h;
	struct lp_stage *st;
	unsigned int order;		/* install order from Core (0 = unknown: after every known one) */
	unsigned long long seq;		/* registration counter */
	unsigned long calls, sets, faults;
	unsigned int fault_run;
};

#define S(n, k, sz, fx) { .name = n, .kind = k, .size = sz, .fixed = fx }
static struct lp_stage stages[] = {
	S(LP_STAGE_PQ_TMO_LUT, LP_BLOB, 256 * 4, 1),
	S(LP_STAGE_PQ_HDR_ACTIVE, LP_BOOL, 0, 0),
	S(LP_STAGE_PQ_3DLUT, LP_BLOB, 0x7328, 1),
	S(LP_STAGE_AUDIO_LAYOUT, LP_BLOB, 32, 1),
	S(LP_STAGE_AUDIO_PASSTHRU, LP_BOOL, 0, 0),
	S(LP_STAGE_HDMIRX_EDID, LP_BLOB, 512, 0),
	S(LP_STAGE_CEC_RX, LP_BLOB, 16, 0),
	S(LP_STAGE_DISP_3D, LP_BOOL, 0, 0),
	S(LP_STAGE_DISP_BLACK, LP_BOOL, 0, 0),
	S(LP_STAGE_SELFTEST_BOOL, LP_BOOL, 0, 0),
	S(LP_STAGE_SELFTEST_BLOB, LP_BLOB, 16, 1),
};
#undef S
#define NSTAGES ((int)(sizeof(stages) / sizeof(stages[0])))

#define LP_ORDER_MAX 32
static struct { char module[56]; unsigned int order; } order_tab[LP_ORDER_MAX];
static int order_n;

static lp_rw_t lp_lock_all;
static lp_mutex_t lp_order_lock;
static unsigned long long lp_seq;
static int lp_nhandlers;

static struct lp_stage *find_stage(const char *name)
{
	int i;

	if (!name)
		return NULL;
	for (i = 0; i < NSTAGES; i++)
		if (!strcmp(stages[i].name, name))
			return &stages[i];
	return NULL;
}

static unsigned int install_order(const char *module)
{
	unsigned int o = 0;
	int i;

	lp_lock(&lp_order_lock);
	for (i = 0; i < order_n; i++)
		if (!strcmp(order_tab[i].module, module))
			o = order_tab[i].order;
	lp_unlock(&lp_order_lock);
	return o;
}

int lp_core_set_install_order(const char *module, unsigned int order)
{
	int i, r = 0;

	if (!module || !*module || strlen(module) >= sizeof(order_tab[0].module))
		return -EINVAL;
	lp_lock(&lp_order_lock);
	for (i = 0; i < order_n; i++)
		if (!strcmp(order_tab[i].module, module))
			break;
	if (i == order_n) {
		if (order_n == LP_ORDER_MAX) {
			r = -ENOSPC;
			goto out;
		}
		strcpy(order_tab[order_n++].module, module);
	}
	order_tab[i].order = order;
out:
	lp_unlock(&lp_order_lock);
	return r;
}

/* call order: priority ascending, then install order (known before unknown), then registration */
static int before(const struct lumen_port_reg *a, const struct lumen_port_reg *b)
{
	unsigned int oa = a->order ? a->order : ~0u, ob = b->order ? b->order : ~0u;

	if (a->h.priority != b->h.priority)
		return a->h.priority < b->h.priority;
	if (oa != ob)
		return oa < ob;
	return a->seq < b->seq;
}

int lp_core_bind(const char *stage)
{
	struct lp_stage *st = find_stage(stage);

	if (!st)
		return -ENOENT;
	st->bound = 1;
	return 0;
}

unsigned int lumen_port_v1_stage_kind(const char *stage, unsigned int *size)
{
	struct lp_stage *st = find_stage(stage);

	if (!st || !st->bound)
		return 0;
	if (size)
		*size = st->size;
	return st->kind;
}

int lumen_port_v1_register(const struct lumen_port_handler *h, struct lumen_port_reg **out)
{
	struct lumen_port_reg *r;
	struct lp_stage *st;
	int i, k;

	if (!h || !out || !h->fn)
		return -EINVAL;
	*out = NULL;
	/* same major only; a client of a newer minor may rely on stages or fields this hub lacks */
	if ((h->abi >> 16) != LUMEN_PORT_API || (h->abi & 0xffff) > LUMEN_PORT_API_MINOR ||
	    h->size < sizeof(struct lumen_port_handler))
		return -EPROTO;
	st = find_stage(h->stage);
	if (!st || !st->bound)
		return -ENOENT;
	r = lp_zalloc(sizeof(*r));
	if (!r)
		return -ENOMEM;
	r->h = *h;
	r->st = st;
	r->order = install_order(lp_owner_name(h->owner));
	lp_rw_write(&lp_lock_all);
	for (i = 0; i < st->n; i++)
		if (st->r[i]->h.owner == h->owner && st->r[i]->h.fn == h->fn) {
			lp_rw_write_end(&lp_lock_all);
			lp_free(r);
			return -EEXIST;
		}
	if (st->n == LUMEN_PORT_MAX_HANDLERS) {
		lp_rw_write_end(&lp_lock_all);
		lp_free(r);
		return -ENOSPC;
	}
	r->seq = ++lp_seq;
	for (k = st->n; k > 0 && before(r, st->r[k - 1]); k--)
		st->r[k] = st->r[k - 1];
	st->r[k] = r;
	st->n++;
	st->gen++;
	lp_nhandlers++;
	lp_rw_write_end(&lp_lock_all);
	lp_log("%s: %s/%s registered, priority %d, install order %u, position %d of %d", st->name,
	       lp_owner_name(h->owner), h->name ? h->name : "-", h->priority, r->order, k + 1, st->n);
	*out = r;
	return 0;
}

void lumen_port_v1_unregister(struct lumen_port_reg *r)
{
	struct lp_stage *st;
	int i, k;

	if (!r)
		return;
	st = r->st;
	lp_rw_write(&lp_lock_all);	/* waits for every running chain */
	for (i = 0; i < st->n; i++)
		if (st->r[i] == r)
			break;
	if (i < st->n) {
		for (k = i; k < st->n - 1; k++)
			st->r[k] = st->r[k + 1];
		st->r[--st->n] = NULL;
		st->gen++;
		lp_nhandlers--;
	}
	lp_rw_write_end(&lp_lock_all);
	lp_log("%s: %s/%s unregistered (calls %lu, sets %lu, faults %lu)", st->name, lp_owner_name(r->h.owner),
	       r->h.name ? r->h.name : "-", r->calls, r->sets, r->faults);
	lp_free(r);
}

static int valid_set(const struct lp_stage *st, const struct lumen_port_value *v, const void *buf)
{
	if (v->kind != st->kind)
		return 0;
	if (st->kind == LP_BOOL)
		return v->num == 0 || v->num == 1;
	if (st->kind == LP_BLOB)
		return v->data == buf && (st->fixed ? v->size == st->size : v->size <= st->size);
	return 1;
}

static int same(const struct lp_stage *st, const struct lumen_port_value *a, const struct lumen_port_value *b)
{
	if (st->kind == LP_BLOB)
		return a->size == b->size && !memcmp(a->data, b->data, a->size);
	return a->num == b->num;
}

int lp_core_run(const char *stage, unsigned int flags, const void *info,
		const struct lumen_port_value *stock, struct lumen_port_value *result)
{
	struct lp_stage *st = find_stage(stage);
	struct lumen_port_value in, out;
	struct lumen_port_ctx ctx;
	unsigned char *cur, *nxt, *t;
	int i, changed;

	if (!st || !st->bound)
		return -ENOENT;
	if (!stock || !result || stock->kind != st->kind || result->kind != st->kind)
		return -EINVAL;
	if (st->kind == LP_BLOB && (!stock->data || !result->data || stock->size > st->size))
		return -EINVAL;
	lp_lock(&st->run_lock);
	cur = st->buf[0];
	nxt = st->buf[1];
	in = *stock;
	if (st->kind == LP_BLOB) {
		memcpy(cur, stock->data, stock->size);
		in.data = cur;
	}
	ctx.stage = st->name;
	ctx.run = ++st->runs;
	ctx.flags = flags;
	ctx.info = info;
	lp_rw_read(&lp_lock_all);
	for (i = 0; i < st->n; i++) {
		struct lumen_port_reg *r = st->r[i];
		int rc;

		if (r->fault_run >= LUMEN_PORT_MAX_FAULTS || !lp_get(r->h.owner))
			continue;
		out = in;
		if (st->kind == LP_BLOB) {
			memcpy(nxt, cur, in.size);	/* out starts as a copy of the input: a no-op handler passes */
			out.data = nxt;
		}
		rc = r->h.fn(r->h.priv, &ctx, &in, &out);
		lp_put(r->h.owner);
		r->calls++;
		if (rc == LUMEN_PORT_SET && valid_set(st, &out, nxt)) {
			in = out;
			if (st->kind == LP_BLOB) {
				t = cur; cur = nxt; nxt = t;
				in.data = cur;
			}
			r->sets++;
			r->fault_run = 0;
		} else if (rc == LUMEN_PORT_PASS) {
			r->fault_run = 0;
		} else {
			r->faults++;
			if (++r->fault_run == LUMEN_PORT_MAX_FAULTS)
				lp_log("%s: %s/%s skipped after %d faults in a row (last %d)", st->name,
				       lp_owner_name(r->h.owner), r->h.name ? r->h.name : "-", LUMEN_PORT_MAX_FAULTS, rc);
		}
	}
	lp_rw_read_end(&lp_lock_all);
	changed = !same(st, &in, stock);
	result->num = in.num;
	result->size = in.size;
	if (st->kind == LP_BLOB)
		memcpy(result->data, cur, in.size);
	st->buf[0] = cur;
	st->buf[1] = nxt;
	lp_unlock(&st->run_lock);
	return changed;
}

#define ADD(...) do { int _w = snprintf(buf + o, len > o ? len - o : 0, __VA_ARGS__); \
	o += _w; if (o > len) o = len; } while (0)

int lp_core_show_stages(char *buf, int len)
{
	int o = 0, i, k;

	lp_rw_read(&lp_lock_all);
	for (i = 0; i < NSTAGES; i++) {
		struct lp_stage *st = &stages[i];

		ADD("%s kind=%u size=%u bound=%d runs=%llu handlers=%d\n", st->name, st->kind, st->size, st->bound,
		    st->runs, st->n);
		for (k = 0; k < st->n; k++) {
			struct lumen_port_reg *r = st->r[k];

			ADD("  %d %s/%s priority=%d install=%u seq=%llu calls=%lu sets=%lu faults=%lu %s\n", k + 1,
			    lp_owner_name(r->h.owner), r->h.name ? r->h.name : "-", r->h.priority, r->order, r->seq,
			    r->calls, r->sets, r->faults, r->fault_run >= LUMEN_PORT_MAX_FAULTS ? "skipped" : "ok");
		}
	}
	lp_rw_read_end(&lp_lock_all);
	return o;
}

int lp_core_show_order(char *buf, int len)
{
	int o = 0, i;

	lp_lock(&lp_order_lock);
	for (i = 0; i < order_n; i++)
		ADD("%s=%u\n", order_tab[i].module, order_tab[i].order);
	lp_unlock(&lp_order_lock);
	return o;
}

int lp_core_handlers(void)
{
	return lp_nhandlers;
}

int lp_core_stage_handlers(const char *stage, unsigned long long *gen)
{
	struct lp_stage *st = find_stage(stage);
	int n;

	if (!st)
		return -ENOENT;
	lp_rw_read(&lp_lock_all);
	n = st->n;
	if (gen)
		*gen = st->gen;
	lp_rw_read_end(&lp_lock_all);
	return n;
}

int lp_core_init(void)
{
	int i;

	lp_rw_init(&lp_lock_all);
	lp_mutex_init(&lp_order_lock);
	for (i = 0; i < NSTAGES; i++) {
		struct lp_stage *st = &stages[i];
		unsigned int sz = st->kind == LP_BLOB ? st->size : 8;

		lp_mutex_init(&st->run_lock);
		st->buf[0] = lp_zalloc(sz);
		st->buf[1] = lp_zalloc(sz);
		if (!st->buf[0] || !st->buf[1]) {
			lp_core_exit();
			return -ENOMEM;
		}
	}
	lp_core_bind(LP_STAGE_SELFTEST_BOOL);
	lp_core_bind(LP_STAGE_SELFTEST_BLOB);
	return 0;
}

void lp_core_exit(void)
{
	int i;

	for (i = 0; i < NSTAGES; i++) {
		lp_free(stages[i].buf[0]);
		lp_free(stages[i].buf[1]);
		stages[i].buf[0] = stages[i].buf[1] = NULL;
		stages[i].bound = 0;
	}
}
