// SPDX-License-Identifier: GPL-2.0
/*
 * Host test of Lumen HDR's hub client (../lumen_hdr_main.c, built here from the exact file with client_shim.h): the test
 * plays the hub's picture binding and calls the handler the client registered on pq.tmo_lut the way the binding's tick
 * does (struct lumen_port_pq_info, a 256-point blob out). It checks when the client passes (the vendor curve: off, mode
 * 1 or <= 0, no HDR10, the driver refused, a hub of an older info, a blob of another size), when it hands on a curve
 * (HDR10 with a histogram or, with meta_mode, the stream's metadata), that the curve is a valid one, that a curve is
 * handed on again unchanged while no rewrite is due and rewritten at once when the driver has not taken it or the
 * scene cut, the custom LUT of mode 2, hdr10_type, restore, register at load and unregister at unload.
 *   sh kernel/test/client_test.sh (suite lumen_hdr_mt9681)
 */
#include "../lumen_hdr_main.c"

int host_verbose;
unsigned long jiffies = 100000;
struct kobject host_kobj;
struct kobject *kernel_kobj = &host_kobj;

static const struct lumen_port_handler *registered;
static int n_register, n_unregister, register_rc;
static struct lumen_port_reg *the_reg = (struct lumen_port_reg *)&host_kobj;

int lumen_port_v1_register(const struct lumen_port_handler *h, struct lumen_port_reg **out)
{
	n_register++;
	if (register_rc)
		return register_rc;
	registered = h;
	*out = the_reg;
	return 0;
}

void lumen_port_v1_unregister(struct lumen_port_reg *r)
{
	if (r == the_reg)
		n_unregister++;
	registered = NULL;
}

static int fails, passes;
#define CHECK(c, what) do { if (c) { passes++; printf("ok   %s\n", what); } else { fails++; printf("FAIL %s\n", what); } } while (0)

static struct lumen_port_pq_info info;
static u32 buf[LP_PQ_POINTS], in_buf[LP_PQ_POINTS];
static struct lumen_port_value in_v = { .kind = LP_BLOB, .size = sizeof(in_buf), .data = in_buf };
static struct lumen_port_value out_v = { .kind = LP_BLOB, .size = sizeof(buf), .data = buf };
static struct lumen_port_ctx ctx = { .stage = LP_STAGE_PQ_TMO_LUT, .info = &info };

/* a bright scene: most pixels mid grey, a few highlights up to about 1000 nits (bins over the 10-bit PQ range) */
static void scene(unsigned int peak_bin)
{
	unsigned int k;

	info.hist_ok = 1;
	info.bins = 32;
	for (k = 0; k < info.bins; k++)
		info.hist[k] = k < 16 ? 20000 : 0;
	info.hist[peak_bin] = 400;
}

static void hdr10(void)
{
	memset(&info, 0, sizeof(info));
	info.size = sizeof(info);
	info.hdr_type = 1;
	info.hdr10 = 1;
	info.dt_ms = 100;
	info.written = 1;
	ctx.flags = LP_PQ_HDR10;
	scene(24);
}

/* one tick of the binding: the handler's answer, the curve in buf */
static unsigned long step_ms = 100;

static int tick(void)
{
	memset(buf, 0xee, sizeof(buf));
	memset(in_buf, 0, sizeof(in_buf));
	jiffies += step_ms;
	ctx.run++;
	return registered->fn(registered->priv, &ctx, &in_v, &out_v);
}

static int untouched(void)
{
	unsigned int k;

	for (k = 0; k < LP_PQ_POINTS; k++)
		if (buf[k] != 0xeeeeeeeeu)
			return 0;
	return 1;
}

static int valid_curve(const u32 *c)
{
	unsigned int k;

	for (k = 0; k < LP_PQ_POINTS; k++)
		if (c[k] > LP_PQ_MAX_CODE || (k && c[k] < c[k - 1]))
			return 0;
	return c[LP_PQ_POINTS - 1] > 0;
}

int main(void)
{
	u32 first[LP_PQ_POINTS], custom[LP_PQ_POINTS];
	char text[4096];
	unsigned int k, e0;
	int r;

	register_rc = -ENOENT;
	CHECK(lh_init() == -ENOENT && !registered, "load on a kernel whose hub has no bound picture path: refused (-ENOENT)");
	register_rc = 0;
	CHECK(lh_init() == 0 && registered && n_register == 2, "load: registers once on the hub");
	CHECK(!strcmp(registered->stage, LP_STAGE_PQ_TMO_LUT) && registered->priority == 100 &&
	      registered->abi == LUMEN_PORT_ABI && registered->size == sizeof(struct lumen_port_handler),
	      "the handler: pq.tmo_lut, priority 100, this API, its size");

	hdr10();
	CHECK(tick() == LUMEN_PORT_PASS && untouched(), "loaded with the defaults (enable 0): the vendor curve");
	enable = 1;
	CHECK(tick() == LUMEN_PORT_PASS && untouched(), "enable 1, mode 1 (observe): the vendor curve");
	mode = 3;
	r = tick();
	CHECK(r == LUMEN_PORT_SET && valid_curve(buf) && n_emits == 1, "HDR10, mode 3: a curve (monotonic, codes 0..1023)");
	memcpy(first, buf, sizeof(first));
	for (k = 0; k < 200; k++)
		tick();		/* 20 s of one scene: the peak settled */
	e0 = n_emits;
	memcpy(first, buf, sizeof(first));
	r = tick();
	CHECK(r == LUMEN_PORT_SET && !memcmp(buf, first, sizeof(first)) && n_emits == e0,
	      "a steady scene: the same curve handed on again, no rewrite");
	info.written = 0;
	r = tick();
	CHECK(r == LUMEN_PORT_SET && n_emits == e0 + 1, "the driver has not taken the last curve: rewritten at once");
	info.written = 1;
	step_ms = 10;
	info.dt_ms = 10;
	e0 = n_emits;
	for (k = 0; k < 40; k++) {
		scene(k % 2 ? 31 : 12);	/* the scene peak jumps every 10 ms */
		tick();
	}
	CHECK(n_emits > e0 && n_emits - e0 <= 40 * 10 / 80 + 1, "a busy scene: at most one rewrite per min_write_ms (80 ms)");
	step_ms = 100;
	info.dt_ms = 100;

	info.hdr10 = 0;
	info.hdr_type = 2;
	ctx.flags = 0;
	CHECK(tick() == LUMEN_PORT_PASS && untouched() && !lh_have_cur, "no HDR10 (another type): the vendor curve, the scene forgotten");
	hdr10();
	e0 = n_emits;
	CHECK(tick() == LUMEN_PORT_SET && n_emits == e0 + 1, "HDR10 again: a curve at once");

	info.refused = 1;
	CHECK(tick() == LUMEN_PORT_PASS && untouched() && n_refused > 0, "the driver refused writes: the vendor curve");
	info.refused = 0;

	hdr10_type = 5;
	info.hdr10 = 0;
	info.hdr_type = 5;
	CHECK(tick() == LUMEN_PORT_SET, "hdr10_type 5: raw type 5 counts as HDR10");
	info.hdr10 = 1;
	info.hdr_type = 1;
	CHECK(tick() == LUMEN_PORT_PASS, "hdr10_type 5: the hub's HDR10 of another raw type does not");
	hdr10_type = -1;

	hdr10();
	info.hist_ok = 0;
	lh_forget();
	meta_mode = 0;
	CHECK(tick() == LUMEN_PORT_PASS, "no histogram, no metadata mode, no curve yet: the vendor curve");
	meta_mode = 1;
	info.meta_ok = 1;
	info.max_cll = 1000;
	r = tick();
	CHECK(r == LUMEN_PORT_SET && valid_curve(buf) && lh_meta_nits_now == 1000,
	      "no histogram, meta_mode 1 with MaxCLL 1000: a curve from the stream's peak");
	info.max_cll = 0;
	info.max_lum = 40000000;
	tick();
	CHECK(lh_meta_nits_now == 4000, "MaxCLL missing: the mastering peak (0.0001 nit units) caps instead");
	info.max_lum = 5;
	tick();
	CHECK(lh_meta_nits_now == 0, "an implausible mastering peak: no metadata peak");
	meta_mode = 0;

	hdr10();
	mode = 2;
	CHECK(tick() == LUMEN_PORT_PASS && untouched(), "mode 2 without a custom LUT: the vendor curve");
	for (k = 0; k < LP_PQ_POINTS; k++)
		custom[k] = k * 4 > 1023 ? 1023 : k * 4;
	text[0] = 0;
	for (k = 0; k < LP_PQ_POINTS; k++)
		snprintf(text + strlen(text), sizeof(text) - strlen(text), "%u ", custom[k]);
	CHECK(custom_lut_store(NULL, NULL, text, strlen(text)) == (ssize_t)strlen(text), "custom LUT: 256 codes taken");
	CHECK(tick() == LUMEN_PORT_SET && !memcmp(buf, custom, sizeof(custom)), "mode 2: the custom LUT handed on");
	text[0] = 0;
	for (k = 0; k < LP_PQ_POINTS; k++)
		snprintf(text + strlen(text), sizeof(text) - strlen(text), "%u ", k == 10 ? 0 : custom[k]);
	CHECK(custom_lut_store(NULL, NULL, text, strlen(text)) == -EINVAL, "custom LUT: 256 codes with a falling one refused");
	CHECK(custom_lut_store(NULL, NULL, "5 6 7", 5) == -EINVAL, "custom LUT: fewer than 256 codes refused");
	mode = 3;

	r = 0;
	info.size = sizeof(info) - 4;
	CHECK(tick() == LUMEN_PORT_PASS && untouched(), "a hub with an older (shorter) info: the vendor curve");
	info.size = sizeof(info);
	out_v.size = sizeof(buf) / 2;
	CHECK(tick() == LUMEN_PORT_PASS, "a blob of another size: the vendor curve");
	out_v.size = sizeof(buf);
	ctx.info = NULL;
	CHECK(tick() == LUMEN_PORT_PASS, "no facts: the vendor curve");
	ctx.info = &info;

	CHECK(tick() == LUMEN_PORT_SET, "on again");
	CHECK(stats_show(NULL, NULL, text) > 0 && strstr(text, "enable 1 mode 3 ") == text && strstr(text, " hdr10 1 ") &&
	      strstr(text, " pq_active "), "stats: the first line the Store module reads (enable, hdr10, pq_active)");
	restore_store(NULL, NULL, "1", 1);
	CHECK(enable == 0 && tick() == LUMEN_PORT_PASS && untouched(), "restore: enable 0, the vendor curve");
	mode = 0;
	enable = 1;
	CHECK(tick() == LUMEN_PORT_PASS, "mode 0: the vendor curve");

	lh_exit();
	CHECK(n_unregister == 1 && !registered, "unload: unregistered from the hub (it puts the vendor curve back)");
	printf("client_host: %d ok, %d failed\n", passes, fails);
	return fails ? 1 : 0;
}
