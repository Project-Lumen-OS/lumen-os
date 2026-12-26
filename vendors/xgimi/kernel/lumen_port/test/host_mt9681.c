// SPDX-License-Identifier: GPL-2.0
/*
 * host_mt9681.c: host test of the MT9681 picture binding of the Lumen kernel hub (bind_mt9681.c + bind_mt9681_pq.c,
 * built with LP_HOST and the real registry and chain, lumen_port_core.c) against stand-ins of the stock drivers: a 64 KiB
 * PQ shared memory (VR) with the proven layout, the CFD update of utpa2k, and mik's MI_DISP calls, whose TMO LUT write
 * refuses like utpa2k does (customer bit clear or block too small) and otherwise writes the 256-point block into the
 * VR. Checks: the read-only layout probe, nothing without a handler, the HDR10-only reads, the write rules (HDR10 only,
 * stock value, the curve written last, the PQ dropping the customer mode, clamp, decreasing curve), the stock state
 * back byte for byte on every leave (other signal, stock value, no handler, no window, suspend, unload), refusals and
 * a failing display API until the handler set changes. PictureBindingTest builds and runs it.
 */
#include "host_kernel.h"
#include "lp_os.h"
#include "../bind_mt9681.c"
#include "../bind_mt9681_pq.c"

int host_verbose;
unsigned long jiffies = 100000;
struct task_struct host_task;
struct kobject host_kobj;

static int fails;
#define CHECK(c, msg) do { if (c) printf("ok   %s\n", msg); else { printf("FAIL %s\n", msg); fails++; } } while (0)
#define MUST(c) do { if (!(c)) { printf("FAIL setup: %s (line %d)\n", #c, __LINE__); return 1; } } while (0)

/* ---- the stock drivers ---- */
static u8 vr[0x10000], vr0[0x10000];
u8 KDrv_XC_VR_ReadByte(u32 a) { return a < sizeof(vr) ? vr[a] : 0; }
void KDrv_XC_VR_WriteByte(u32 a, u8 v) { if (a < sizeof(vr)) vr[a] = v; }
static int cfd_updates;
u32 MApi_XC_HDR_Control(u32 type, void *p)
{
	struct cfd_ctrl *c = p;
	struct cfd_cus_ip *ip = c->param;

	if (type == XC_HDR_CTRL_CFD && c->type == CFD_CTRL_UPDATE_CUS_IP && ip->ip == PQ_IP_TMO)
		cfd_updates++;
	return XC_RET_OK;
}

static int handle_ok = 1, getattr_fail, setattr_fail, hist_fail, meta_fail;
static u32 hdr_now = 1, meta_cll = 1000;
static int n_handle, n_type, n_hist, n_luma, n_meta, n_set, n_set_ok;
static struct mi_tmo_lut set_last;

int MI_DISP_GetHandle(struct mi_disp_query *q, mi_handle_t *h)
{
	n_handle++;
	if (!handle_ok || strcmp(q->name, "MI_DISP_HD0"))
		return -1;
	*h = 0x77;
	return 0;
}

int MI_DISP_GetAttr(mi_handle_t h, u32 type, void *in, void *out)
{
	if (type == MI_ATTR_HDR_TYPE) {
		n_type++;
		if (getattr_fail)
			return -1;
		*(u32 *)out = hdr_now;
		return 0;
	}
	if (type == MI_ATTR_HDR_META) {
		struct mi_hdr_meta *m = out;

		n_meta++;
		if (meta_fail)
			return -1;
		m->cll_flag = 1;
		m->max_cll = meta_cll;
		m->max_fall = 400;
		m->master_flag = 1;
		m->max_lum = 10000000;
		m->min_lum = 50;
		return 0;
	}
	return -1;
}

static u32 vr32(u32 a) { return vr[a] | vr[a + 1] << 8 | vr[a + 2] << 16 | (u32)vr[a + 3] << 24; }

/* utpa2k's customer block write (MDrv_PQ_Set_CustomerIp_Parameter_U2): refuses unless the TMO is in customer mode
 * with a block of at least 0x608 bytes; then the 256-point block lands in the VR at the descriptor's offset */
int MI_DISP_SetAttr(mi_handle_t h, u32 type, void *in)
{
	struct mi_tmo_lut *l = in;
	u32 at = vr32(0x2e0), size = vr[0x2e4] | vr[0x2e5] << 8;
	int i;

	n_set++;
	if (type != MI_ATTR_TMO_1DLUT)
		return -1;
	set_last = *l;
	if (setattr_fail || !(vr[0x2a1] & 0x02) || size < 0x608 || at + 0x608 > sizeof(vr))
		return -1;
	vr[at] = 0x07; vr[at + 1] = 0; vr[at + 2] = 0; vr[at + 3] = 0xff;
	vr[at + 4] = l->flag0; vr[at + 5] = l->flag1; vr[at + 6] = l->flag2; vr[at + 7] = l->flag3;
	for (i = 0; i < 256; i++) {
		memcpy(vr + at + 8 + 2 * i, &l->in[i], 2);
		memcpy(vr + at + 0x208 + 4 * i, &l->out[i], 4);
	}
	n_set_ok++;
	return 0;
}

int MI_DISP_GetPictureParam(mi_handle_t h, u32 type, void *in, void *out)
{
	if (type == MI_PP_HIST_INFO) {
		((struct mi_hist_info *)out)->luma_bins = 32;
		return 0;
	}
	if (type == MI_PP_HIST_DATA) {
		struct mi_hist_in *hi = in;
		struct mi_hist_out *ho = out;
		int i;

		n_hist++;
		if (hist_fail)
			return -1;
		for (i = 0; i < hi->bins; i++)
			ho->data[i] = 100 + i;
		ho->bins = hi->bins;
		return 0;
	}
	if (type == MI_PP_LUMA_STATS) {
		struct mi_luma_stats *l = out;

		n_luma++;
		l->bits = 10; l->min = 4; l->max = 900; l->avg = 300;
		return 0;
	}
	return -1;
}

/* ---- a client of pq.tmo_lut ---- */
static u32 curve[LP_PQ_POINTS];
static int answer = LUMEN_PORT_PASS, calls, seen_flags;
static struct lumen_port_pq_info seen;
static struct lp_host_mod client = { "lumen_hdr" };

static int on_tmo(void *p, const struct lumen_port_ctx *c, const struct lumen_port_value *in, struct lumen_port_value *out)
{
	calls++;
	seen_flags = c->flags;
	seen = *(const struct lumen_port_pq_info *)c->info;
	if (answer == LUMEN_PORT_SET)
		memcpy(out->data, curve, sizeof(curve));
	return answer;
}

static struct lumen_port_handler hh = { .abi = LUMEN_PORT_ABI, .size = sizeof(struct lumen_port_handler),
	.stage = LP_STAGE_PQ_TMO_LUT, .priority = 100, .fn = on_tmo, .owner = &client, .name = "curve" };
static struct lumen_port_reg *reg;

static void ramp(u32 k) { u32 i; for (i = 0; i < LP_PQ_POINTS; i++) curve[i] = i * k > 1023 ? 1023 : i * k; }
static int stock_back(void) { return !memcmp(vr, vr0, sizeof(vr)); }
static void tick(void) { mt_tick(); jiffies += 40; }
static int in_vr_block(void) { return vr32(0x2e0) == 0xf800 && vr[0x2e4] == 0x08 && vr[0x2e5] == 0x06 && (vr[0x2a1] & 0x02); }

static void proven_layout(void)
{
	int i;

	memset(vr, 0, sizeof(vr));
	vr[0x2a1] = 0x01;			/* ip 10 shares the byte: kept */
	vr[0x2e6] = 0x08;			/* ip 16 customer bit */
	vr[0x2fa] = 0x00; vr[0x2fb] = 0x80;	/* 3D LUT block at 0x8000 */
	vr[0x2fe] = 0x28; vr[0x2ff] = 0x73;	/* 0x7328 bytes */
	for (i = 0; i < 0x7328; i++)
		vr[0x8000 + i] = (u8)(i * 7 + 3);
	for (i = 0x300; i < 0x920; i++)
		vr[i] = (u8)i;
	memcpy(vr0, vr, sizeof(vr));
}

static int calls_now(void) { return n_handle + n_type + n_hist + n_luma + n_meta + n_set; }

int main(int argc, char **argv)
{
	int c0, s0, i;

	host_verbose = argc > 1;
	MUST(lp_core_init() == 0);

	/* the read-only layout probe */
	proven_layout();
	CHECK(mt_layout_check() == NULL, "layout: the proven X50 layout binds");
	vr[0x2a1] |= 0x02;
	CHECK(mt_layout_check() != NULL, "layout: TMO customer mode already on: not bound");
	proven_layout(); vr[0x2e4] = 0x08;
	CHECK(mt_layout_check() != NULL, "layout: a TMO block descriptor: not bound");
	proven_layout(); vr[0x2e6] = 0;
	CHECK(mt_layout_check() != NULL, "layout: no 3D LUT customer block: not bound");
	proven_layout(); vr[0x2fb] = 0x90;
	CHECK(mt_layout_check() != NULL, "layout: the 3D LUT block elsewhere: not bound");
	proven_layout(); vr[0x2fe] = 0x29;
	CHECK(mt_layout_check() != NULL, "layout: the 3D LUT block of another size: not bound");
	proven_layout(); vr[0xf800 + 0x607] = 1;
	CHECK(mt_layout_check() != NULL, "layout: the VR tail in use: not bound");
	memset(vr, 0, sizeof(vr));
	CHECK(mt_layout_check() != NULL, "layout: an empty VR (another driver set): not bound");
	MUST(lp_bindings_init() == 0);
	CHECK(!mt.bound && lumen_port_v1_stage_kind(LP_STAGE_PQ_TMO_LUT, NULL) == 0, "init on another layout: hub loads, stage not bound");
	CHECK(lumen_port_v1_register(&hh, &reg) == -ENOENT, "a client of an unbound stage is refused (-ENOENT)");
	lp_bindings_exit();

	proven_layout();
	MUST(lp_bindings_init() == 0);
	MUST(lp_bindings_sysfs(&host_kobj) == 0);
	{
		unsigned int size = 0;

		CHECK(mt.bound && lumen_port_v1_stage_kind(LP_STAGE_PQ_TMO_LUT, &size) == LP_BLOB && size == 1024,
		      "init on the proven layout: pq.tmo_lut bound, 256 x u32");
	}
	CHECK(stock_back(), "binding wrote nothing at load");

	/* no handler: no vendor call at all */
	c0 = calls_now();
	CHECK(mt_tick() == MT_IDLE_MS, "no handler: the worker idles");
	tick(); tick();
	CHECK(calls_now() == c0 && stock_back(), "no handler: no display call, the VR untouched");

	/* a handler that passes */
	MUST(lumen_port_v1_register(&hh, &reg) == 0);
	answer = LUMEN_PORT_PASS;
	hdr_now = 1;
	tick();
	CHECK(n_handle == 1 && n_type == 1 && calls == 1, "a handler: the window handle and the HDR type are read, the chain runs");
	CHECK(seen_flags == LP_PQ_HDR10 && seen.hdr10 == 1 && seen.hdr_type == 1 && seen.size == sizeof(seen),
	      "HDR10: flags and info say so");
	CHECK(seen.hist_ok && seen.bins == 32 && seen.hist[0] == 100 && seen.hist[31] == 131 && seen.luma_ok &&
	      seen.luma_max == 900, "HDR10: histogram and luma statistics of this tick in the info");
	CHECK(seen.meta_new && seen.meta_ok && seen.max_cll == 1000 && seen.max_lum == 10000000 && seen.cll_flag == 1,
	      "HDR10: the stream metadata read on the first HDR10 tick");
	CHECK(n_set == 0 && stock_back(), "every handler passes: nothing written");
	tick();
	CHECK(!seen.meta_new && seen.meta_ok && seen.max_cll == 1000, "metadata kept between reads");
	CHECK(seen.dt_ms == 40, "dt_ms is the time since the previous run");
	jiffies += 500;
	tick();
	CHECK(seen.meta_new && n_meta == 2, "metadata read again after meta_ms");
	s0 = n_hist;
	hdr_now = 0;
	c0 = n_meta + n_luma;
	tick();
	CHECK(n_hist == s0 && n_meta + n_luma == c0 && seen.hdr10 == 0 && seen_flags == 0 && !seen.hist_ok,
	      "not HDR10: no histogram, luma or metadata read (the vendor log stays quiet)");
	hdr_now = 1;
	tick();
	CHECK(seen.meta_new, "back on HDR10: metadata read at once");

	/* the curve */
	ramp(4);
	answer = LUMEN_PORT_SET;
	tick();
	CHECK(n_set == 1 && n_set_ok == 1 && in_vr_block(), "a curve on HDR10: customer mode on (VR tail block), written");
	CHECK(set_last.points == 0x200 && set_last.in[0] == 0 && set_last.in[255] == 1020 && set_last.out[100] == curve[100]
	      && set_last.flag0 == 0x02 && set_last.flag1 == 0 && set_last.flag2 == 0x01 && set_last.flag3 == 0,
	      "the LUT: 256 points, in = 4 * i, the chain's codes, flags PQ in / gamma out");
	CHECK(vr[0xf800] == 0x07 && vr[0xf803] == 0xff && vr[0xf804] == 0x02 && vr[0xf806] == 0x01, "the block landed in the VR tail");
	CHECK(vr[0x2a1] == 0x03, "only the TMO bit was added to the shared mode byte");
	tick();
	CHECK(n_set == 1 && seen.written && seen.pq_active, "the same curve again: nothing written; info says written and active");
	ramp(3);
	tick();
	CHECK(n_set == 2, "another curve: written");
	vr[0x2a1] &= ~0x02;			/* a PQ table reload drops the customer bit */
	tick();
	CHECK(n_set == 3 && (vr[0x2a1] & 0x02), "the PQ dropped the customer mode: set again and the curve written again");
	curve[255] = 5000;
	tick();
	CHECK(n_set == 4 && set_last.out[255] == 1023, "codes above 1023 are clamped");
	ramp(3);
	tick();
	curve[10] = 0;
	tick();
	CHECK(n_set == 5 && stock_back() && mt.bad_curve == 1, "a decreasing curve: never written, the stock state back");
	ramp(3);
	tick();
	CHECK(n_set == 6 && in_vr_block(), "a good curve again: written");

	/* every leave gives the stock state back byte for byte */
	c0 = cfd_updates;
	hdr_now = 0;
	tick();
	CHECK(stock_back() && cfd_updates == c0 + 1 && n_set == 6, "another signal: stock back (CFD updated), nothing written");
	tick();
	CHECK(n_set == 6 && stock_back(), "not HDR10 with a curve from the chain: still nothing written");
	hdr_now = 1;
	tick();
	CHECK(n_set == 7 && in_vr_block(), "HDR10 again: the curve again");
	memset(curve, 0, sizeof(curve));
	tick();
	CHECK(stock_back() && n_set == 7, "the stock value (all zero) from the chain: stock back");
	ramp(3);
	tick();
	answer = LUMEN_PORT_PASS;
	tick();
	CHECK(stock_back() && n_set == 8, "every handler passes again: stock back");
	answer = LUMEN_PORT_SET;
	tick();
	CHECK(n_set == 9 && in_vr_block(), "SET again: written");
	handle_ok = 0;
	mt.have_h = 0;
	tick();
	CHECK(stock_back(), "no video window: stock back");
	handle_ok = 1;
	jiffies += 1000;
	tick();
	CHECK(n_set == 10 && in_vr_block(), "window back: written again");
	mt_pm(NULL, PM_SUSPEND_PREPARE, NULL);
	CHECK(stock_back(), "suspend: stock back at once");
	jiffies += 2000;		/* a handle retry would be due */
	c0 = calls_now();
	tick(); tick();
	CHECK(calls_now() == c0, "while suspended: no display call");
	mt_pm(NULL, PM_POST_SUSPEND, NULL);
	tick();
	CHECK(n_set == 11 && in_vr_block(), "after resume: written again");

	/* refusals and a failing display API: nothing until the handler set changes */
	setattr_fail = 1;
	ramp(2);
	for (i = 0; i < LP_PQ_MAX_REFUSED; i++)
		tick();
	CHECK(mt.refused && stock_back(), "five refused writes: refused, stock back");
	s0 = n_set;
	tick(); tick();
	CHECK(n_set == s0 && seen.refused, "refused: no more writes, the client is told");
	setattr_fail = 0;
	tick();
	CHECK(n_set == s0, "refused stays while the handler set is the same");
	lumen_port_v1_unregister(reg);
	tick();
	CHECK(stock_back(), "no handler: stock back");
	MUST(lumen_port_v1_register(&hh, &reg) == 0);
	tick();
	CHECK(!mt.refused && n_set == s0 + 1 && in_vr_block(), "a new handler set: writes again");
	getattr_fail = 1;
	for (i = 0; i < MT_MAX_API_ERRORS - 10; i++) {
		mt_tick();
		jiffies += 1000;
	}
	getattr_fail = 0;
	tick();
	getattr_fail = 1;
	for (i = 0; i < MT_MAX_API_ERRORS - 10; i++) {
		mt_tick();
		jiffies += 1000;
	}
	CHECK(!mt.dead, "failed reads with a good one between: not counted as one run");
	getattr_fail = 0;
	jiffies += 1000;
	tick();
	getattr_fail = 1;
	for (i = 0; i <= MT_MAX_API_ERRORS; i++) {
		mt_tick();
		jiffies += 1000;
	}
	CHECK(mt.dead && stock_back(), "the display API keeps failing: picture path off, stock back");
	getattr_fail = 0;
	c0 = calls_now();
	tick();
	CHECK(calls_now() == c0, "off: no display call while the handler set is the same");
	lumen_port_v1_unregister(reg);
	MUST(lumen_port_v1_register(&hh, &reg) == 0);
	jiffies += 1000;
	tick();
	CHECK(!mt.dead && in_vr_block(), "a new handler set: the picture path again");

	/* an HDR10 type of another driver set, a busy tail */
	hdr10_type = -1;
	tick();
	CHECK(stock_back() && !seen.hdr10, "hdr10_type -1: never HDR10, stock");
	hdr_now = 0xffffffff;
	tick();
	CHECK(stock_back() && !seen.hdr10, "hdr10_type -1: not even a type that reads as -1");
	hdr_now = 1;
	hdr10_type = 1;
	vr[0xf900] = 1;
	vr0[0xf900] = 1;
	s0 = n_set;
	tick();
	CHECK(n_set == s0 && mt.refused && stock_back(), "the VR tail in use at enter: refused, nothing written");
	vr[0xf900] = 0;
	vr0[0xf900] = 0;
	lumen_port_v1_unregister(reg);
	tick();
	MUST(lumen_port_v1_register(&hh, &reg) == 0);
	tick();
	CHECK(in_vr_block(), "tail free and a new handler set: written");

	/* the client goes, then the hub */
	lumen_port_v1_unregister(reg);
	tick();
	CHECK(stock_back(), "the client unloads: stock back on the next tick");
	MUST(lumen_port_v1_register(&hh, &reg) == 0);
	tick();
	CHECK(in_vr_block(), "written once more");
	lp_bindings_exit();
	CHECK(stock_back() && !mt.bound, "hub unload: stock back byte for byte");

	printf("%s: %d failed\n", fails ? "FAIL" : "PASS", fails);
	return fails ? 1 : 0;
}
