// SPDX-License-Identifier: GPL-2.0
/*
 * bind_mt9681.c: the MT9681 picture binding of the Lumen kernel hub (profile k192: X50 Ultra, Ultra Max, TITAN, RS30,
 * MIRA, AURA kernels). It owns stage pq.tmo_lut (lumen_port.h): the 256-point HDR10 tone curve of the stock MI display
 * stack (mik.ko MI_DISP, utpa2k.ko, kdrv_xc.ko). Moved here from Lumen HDR, which ran it live on an X50 Ultra (stock
 * v1.3.38): the TMO customer mode in memory (bind_mt9681_pq.c, unchanged) and the reads and the LUT write of its tick.
 *
 * Bind: only when the PQ shared memory (VR) has the layout the write path was proven on, read only at load: the TMO
 * customer bit clear and its block descriptor empty, the 3D LUT the only provisioned customer block (VR 0x8000 +
 * 0x7328), the VR tail block the write path borrows all zero. Else the stage is not bound (a client's register gets
 * -ENOENT) and the hub touches nothing of the picture path.
 *
 * Worker (a kthread; while pq.tmo_lut has no handler it makes no vendor call): per tick the HDR type of the main
 * window (GetAttr 0x303); on HDR10 only the luma histogram (0x202), the luma statistics (0x203) and every meta_ms the
 * stream's static metadata (0x306) (with no video every failed histogram read made the vendor driver log four lines);
 * then the chain with the stock value (all zero = the vendor curve). The final value is written only on HDR10, only
 * when it differs from the stock value and from the curve written last (or the PQ dropped the customer mode: written
 * again): customer mode on (once), MI_DISP_SetAttr 0x307 (256 points, in[i] = 4 * i, flags lut_flags). The stock
 * value, another signal, no video window, no handler, suspend and unload put the stock state back byte for byte.
 * LP_PQ_MAX_REFUSED refused writes in a row, a customer block the PQ cannot take, or a display API that keeps failing:
 * nothing is written until the stage's handler set changes.
 *
 * /sys/kernel/lumen_port/pq/state  binding, worker and customer mode state (read only)
 * /sys/kernel/lumen_port/pq/vr     echo "OFF LEN" > vr, cat vr: a hex dump of a VR window (read only access)
 */
#include "bind_mt9681_os.h"
#include "lumen_port_core.h"
#include "bind_mt9681_pq.h"

/* ---- mik.ko MI_DISP interface (prototypes and layouts from the stock mik.ko, Lumen HDR the design notes) ---- */
typedef u32 mi_handle_t;
struct mi_disp_query { const char *name; };

extern int MI_DISP_GetHandle(struct mi_disp_query *q, mi_handle_t *h);
extern int MI_DISP_GetAttr(mi_handle_t h, u32 type, void *in, void *out);
extern int MI_DISP_SetAttr(mi_handle_t h, u32 type, void *in);
extern int MI_DISP_GetPictureParam(mi_handle_t h, u32 type, void *in, void *out);
extern u8 KDrv_XC_VR_ReadByte(u32 addr);

#define MI_ATTR_HDR_TYPE	0x303	/* GetAttr: u32 HDR type of the window (CFD control 0xa) */
#define MI_ATTR_HDR_META	0x306	/* GetAttr: static HDR metadata of the window (CFD status), struct mi_hdr_meta */
#define MI_ATTR_TMO_1DLUT	0x307	/* SetAttr: TMO 1D LUT, struct mi_tmo_lut */
#define MI_PP_HIST_INFO		0x201	/* GetPictureParam: histogram bin counts */
#define MI_PP_HIST_DATA		0x202	/* GetPictureParam: histogram bins */
#define MI_PP_LUMA_STATS	0x203	/* GetPictureParam: ACE luma min/max/average (MApi_XC_ACE_GetLumaInfo) */
#define MI_TMO_256P		0x200	/* points field: the 256-point LUT path */
/* GetAttr 0x303 value of HDR10 on the MT9681 drivers (Lumen HDR's live runs: hdr10_type=1) */
#define MT_HDR10_TYPE		1

struct mi_tmo_lut {
	u16 points;
	u16 in[256];
	u16 pad0;
	u32 out[256];
	u32 flag0;
	u8 flag1, pad1[3];
	u32 flag2;
	u8 flag3, pad2[3];
};
static_assert(offsetof(struct mi_tmo_lut, in) == 0x2);
static_assert(offsetof(struct mi_tmo_lut, out) == 0x204);
static_assert(offsetof(struct mi_tmo_lut, flag0) == 0x604);
static_assert(offsetof(struct mi_tmo_lut, flag1) == 0x608);
static_assert(offsetof(struct mi_tmo_lut, flag2) == 0x60c);
static_assert(offsetof(struct mi_tmo_lut, flag3) == 0x610);

struct mi_hist_in { u32 type; u16 bins; u16 pad; };
struct mi_hist_out { u16 bins; u16 pad[3]; u32 *data; };
struct mi_hist_info { u16 luma_bins, hue_bins, sat_bins, sbh_windows, sbh_bins, sbh_slices; };
struct mi_luma_stats { u32 bits, min, max; s32 avg; };
static_assert(offsetof(struct mi_hist_out, data) == 8);

/*
 * GetAttr 0x306 (mik MI_DISP_GetAttr -> xcker MI_DISP_IMPL_XC_Get_CFD_Control(0xf) -> kdrv_xc CFD status): SMPTE ST
 * 2086 mastering display and CTA-861.3 content light level of the stream in the window (decoder SEI, HDMI DRM
 * infoframe). The driver writes 0x38 bytes.
 */
struct mi_hdr_meta {
	u8 master_flag, pad0[3];
	u32 primaries[8];
	u32 max_lum, min_lum;
	u8 cll_flag, pad1[3];
	u32 max_cll, max_fall;
	u32 slack[2];
};
static_assert(offsetof(struct mi_hdr_meta, max_lum) == 0x24);
static_assert(offsetof(struct mi_hdr_meta, cll_flag) == 0x2c);
static_assert(offsetof(struct mi_hdr_meta, max_cll) == 0x30);
static_assert(offsetof(struct mi_hdr_meta, max_fall) == 0x34);
static_assert(LP_PQ_POINTS == 256 && LP_PQ_MAX_BINS >= 32);

/* the proven VR layout (X50 Ultra v1.3.38 live dumps, the Z9X read the same; an earlier change the design notes) */
#define VR_TMO_MODE		0x2a1	/* TMO (ip 11) customer mode byte, bit 0x02 */
#define VR_TMO_BIT		0x02
#define VR_TMO_DESC		0x2e0	/* TMO block descriptor: u32 VR offset + u16 size, all zero = not provisioned */
#define VR_DESC_LEN		6
#define VR_3DLUT_MODE		0x2e6	/* 3D LUT (ip 16) customer mode byte, bit 0x08 */
#define VR_3DLUT_BIT		0x08
#define VR_3DLUT_DESC		0x2fa	/* its descriptor: u32 0x8000, u16 0x7328 (17^3 x 6 + 2 bytes) */
#define VR_3DLUT_AT		0x8000
#define VR_3DLUT_SIZE		0x7328
#define VR_TAIL			0xf800	/* the block bind_mt9681_pq.c borrows (TMO_AREA), 0x608 bytes (TMO_BLOCK) */
#define VR_TAIL_LEN		0x608

#define MT_IDLE_MS		250	/* worker period while the stage has no handler */
#define MT_HANDLE_RETRY_MS	1000
#define MT_MAX_API_ERRORS	50	/* failed HDR type reads in a row: the display API is gone, stop */

static int interval_ms = 40;
static int hdr10_type = MT_HDR10_TYPE;
static int hist_type;		/* MI histogram type, 0 = luma */
static int meta_ms = 500;	/* metadata re-read period while HDR10 plays */
/*
 * Bytes 4..7 of the 256-point block: input transfer, input fraction bits, output transfer, output fraction bits
 * (kdrv_alg MDrv_CFD_TransferCodeToNits: 0 raw, 1 gamma 2.2, 2 PQ): PQ code in, gamma 2.2 code out. Measured live:
 * 0 (raw) reads PQ codes as linear light, too dark.
 */
static uint lut_flags = 0x00010002;
static char *window = "MI_DISP_HD0";
module_param(interval_ms, int, 0644);
module_param(hdr10_type, int, 0644);
module_param(hist_type, int, 0644);
module_param(meta_ms, int, 0644);
module_param(lut_flags, uint, 0644);
module_param(window, charp, 0444);

static DEFINE_MUTEX(mt_lock);
static struct {
	int bound;
	const char *layout;		/* why the layout is not the proven one, NULL = it is */
	struct task_struct *task;
	struct kobject *kobj;
	struct mi_tmo_lut *lut;
	mi_handle_t h;
	int have_h, paused, dead, refused, write_fails, api_errs, last_ok, meta_seen, meta_ok;
	unsigned long last_handle_try, last_tick, last_meta;
	unsigned long long gen;
	u32 hdr_type;
	struct mi_hist_info hinfo;
	struct mi_hdr_meta meta;
	struct lumen_port_pq_info info;
	u32 stock[LP_PQ_POINTS], res[LP_PQ_POINTS], last[LP_PQ_POINTS];
	u32 ticks, runs, writes, write_err, restores, restore_err, hist_ok, hist_err, meta_reads, meta_err, handle_err,
		api_err, bad_curve;
	int last_err;
} mt = { .hdr_type = 0xffffffff };

/* the stock state back (customer mode off, block and descriptor bytes as read); forgets the curve written last */
static void mt_restore(const char *why)
{
	int r;

	mt.last_ok = 0;
	if (!mt_pq_active())
		return;
	r = mt_pq_leave();
	if (r) {
		mt.restore_err++;
		mt.last_err = r;
	} else {
		mt.restores++;
	}
	pr_info("lumen_port: mt9681 stock TMO state back (%s): %d\n", why, r);
}

static int mt_handle(void)
{
	struct mi_disp_query q = { .name = window };
	int r;

	if (mt.have_h)
		return 0;
	if (mt.last_handle_try && time_before(jiffies, mt.last_handle_try + msecs_to_jiffies(MT_HANDLE_RETRY_MS)))
		return -EAGAIN;
	mt.last_handle_try = jiffies;
	r = MI_DISP_GetHandle(&q, &mt.h);
	if (r) {
		mt.handle_err++;
		mt.last_err = r;
		return -ENODEV;
	}
	mt.have_h = 1;
	memset(&mt.hinfo, 0, sizeof(mt.hinfo));
	MI_DISP_GetPictureParam(mt.h, MI_PP_HIST_INFO, NULL, &mt.hinfo);
	pr_info("lumen_port: mt9681 window %s handle 0x%x, histogram bins luma %u\n", window, mt.h, mt.hinfo.luma_bins);
	return 0;
}

/* the HDR10-only reads of one tick into mt.info */
static void mt_read_hdr10(unsigned long now)
{
	struct mi_hist_in hin = { .type = hist_type };
	struct mi_hist_out hout = { .data = mt.info.hist };
	struct mi_luma_stats l = { 0 };
	u32 in_buf[4] = { 0 };
	int bins = mt.hinfo.luma_bins, r;

	if (bins <= 0 || bins > LP_PQ_MAX_BINS)
		bins = 32;
	hin.bins = bins;
	r = MI_DISP_GetPictureParam(mt.h, MI_PP_HIST_DATA, &hin, &hout);
	if (r || hout.bins != bins) {
		mt.hist_err++;
		mt.last_err = r ? r : -EIO;
		memset(mt.info.hist, 0, sizeof(mt.info.hist));
	} else {
		mt.hist_ok++;
		mt.info.hist_ok = 1;
		mt.info.bins = bins;
	}
	if (!MI_DISP_GetPictureParam(mt.h, MI_PP_LUMA_STATS, NULL, &l)) {
		mt.info.luma_ok = 1;
		mt.info.luma_bits = l.bits;
		mt.info.luma_min = l.min;
		mt.info.luma_max = l.max;
		mt.info.luma_avg = l.avg;
	}
	if (!mt.meta_seen || time_after_eq(now, mt.last_meta + msecs_to_jiffies(clamp(meta_ms, 40, 10000)))) {
		mt.meta_seen = 1;
		mt.last_meta = now;
		memset(&mt.meta, 0, sizeof(mt.meta));
		r = MI_DISP_GetAttr(mt.h, MI_ATTR_HDR_META, in_buf, &mt.meta);
		mt.meta_ok = !r;
		mt.meta_reads++;
		if (r) {
			mt.meta_err++;
			memset(&mt.meta, 0, sizeof(mt.meta));
		}
		mt.info.meta_new = 1;
	}
	mt.info.meta_ok = mt.meta_ok;
	mt.info.max_cll = mt.meta.max_cll;
	mt.info.max_fall = mt.meta.max_fall;
	mt.info.max_lum = mt.meta.max_lum;
	mt.info.min_lum = mt.meta.min_lum;
	mt.info.master_flag = mt.meta.master_flag;
	mt.info.cll_flag = mt.meta.cll_flag;
}

/* codes above LP_PQ_MAX_CODE are clamped (as Lumen HDR wrote them); a decreasing curve is never written */
static int mt_curve_ok(u32 *c)
{
	int i;

	for (i = 0; i < LP_PQ_POINTS; i++) {
		if (c[i] > LP_PQ_MAX_CODE)
			c[i] = LP_PQ_MAX_CODE;
		if (i && c[i] < c[i - 1])
			return 0;
	}
	return 1;
}

static void mt_write(const u32 *c)
{
	int r, i;

	if (!mt_pq_active()) {
		r = mt_pq_enter();
		if (r) {
			mt.write_err++;
			mt.last_err = r;
			mt.refused = 1;	/* no usable customer block: nothing written until the handler set changes */
			pr_warn("lumen_port: mt9681 no customer TMO block (%d), not writing until the handlers change\n", r);
			return;
		}
	}
	memset(mt.lut, 0, sizeof(*mt.lut));
	mt.lut->points = MI_TMO_256P;
	for (i = 0; i < LP_PQ_POINTS; i++) {
		mt.lut->in[i] = 4 * i;
		mt.lut->out[i] = c[i];
	}
	mt.lut->flag0 = lut_flags & 0xff;
	mt.lut->flag1 = (lut_flags >> 8) & 0xff;
	mt.lut->flag2 = (lut_flags >> 16) & 0xff;
	mt.lut->flag3 = (lut_flags >> 24) & 0xff;
	r = MI_DISP_SetAttr(mt.h, MI_ATTR_TMO_1DLUT, mt.lut);
	if (r) {
		mt.write_err++;
		mt.last_err = r;
		mt.last_ok = 0;
		if (++mt.write_fails >= LP_PQ_MAX_REFUSED) {
			mt.refused = 1;
			pr_warn("lumen_port: mt9681 TMO LUT refused (%d) %d times, not writing until the handlers change\n", r,
				LP_PQ_MAX_REFUSED);
			mt_restore("refused");
		}
		return;
	}
	mt.write_fails = 0;
	mt.writes++;
	memcpy(mt.last, c, sizeof(mt.last));
	mt.last_ok = 1;
}

/* one tick of the worker; returns the milliseconds to the next one */
static int mt_tick(void)
{
	struct lumen_port_value stock = { .kind = LP_BLOB, .size = sizeof(mt.stock), .data = mt.stock };
	struct lumen_port_value res = { .kind = LP_BLOB, .data = mt.res };
	u32 in_buf[4] = { 0 }, type = 0xffffffff;
	unsigned long long gen = 0;
	unsigned long now;
	int n, r, rc, hdr10, force;

	mutex_lock(&mt_lock);
	mt.ticks++;
	n = lp_core_stage_handlers(LP_STAGE_PQ_TMO_LUT, &gen);
	if (n <= 0 || mt.paused) {
		mt_restore(mt.paused ? "suspend" : "no handler");
		mt.last_tick = 0;
		mutex_unlock(&mt_lock);
		return MT_IDLE_MS;
	}
	if (gen != mt.gen) {
		mt.gen = gen;
		mt.refused = 0;
		mt.write_fails = 0;
		mt.dead = 0;
		mt.api_errs = 0;
	}
	if (mt.dead)
		goto out;
	if (mt_handle()) {
		mt_restore("no video window");
		goto out;
	}
	r = MI_DISP_GetAttr(mt.h, MI_ATTR_HDR_TYPE, in_buf, &type);
	if (r) {
		mt.api_err++;
		mt.last_err = r;
		mt.have_h = 0;
		if (++mt.api_errs > MT_MAX_API_ERRORS) {
			mt.dead = 1;
			pr_warn("lumen_port: mt9681 display API keeps failing (%d), picture path off until the handlers change\n", r);
			mt_restore("display API failing");
		}
		goto out;
	}
	mt.api_errs = 0;
	if (type != mt.hdr_type)
		pr_info("lumen_port: mt9681 hdr type %u -> %u\n", mt.hdr_type, type);
	mt.hdr_type = type;
	now = jiffies;
	memset(&mt.info, 0, sizeof(mt.info));
	mt.info.size = sizeof(mt.info);
	mt.info.hdr_type = type;
	hdr10 = hdr10_type >= 0 && type == (u32)hdr10_type;
	mt.info.hdr10 = hdr10;
	mt.info.dt_ms = mt.last_tick ? jiffies_to_msecs(now - mt.last_tick) : 0;
	mt.last_tick = now;
	if (hdr10)
		mt_read_hdr10(now);
	else
		mt.meta_seen = 0;	/* the next HDR10 tick reads the metadata at once */
	mt.info.written = mt.last_ok;
	mt.info.pq_active = mt_pq_active();
	mt.info.refused = mt.refused;
	rc = lp_core_run(LP_STAGE_PQ_TMO_LUT, hdr10 ? LP_PQ_HDR10 : 0, &mt.info, &stock, &res);
	mt.runs++;
	if (rc < 0) {
		mt.last_err = rc;
		goto out;
	}
	if (!hdr10 || rc == 0 || res.size != sizeof(mt.res)) {
		mt_restore(hdr10 ? "stock curve" : "not HDR10");
		goto out;
	}
	if (mt.refused)
		goto out;
	if (!mt_curve_ok(mt.res)) {
		mt.bad_curve++;
		mt_restore("decreasing curve");
		goto out;
	}
	force = mt_pq_keep();	/* the PQ dropped the customer bit or descriptor (table reload): write again */
	if (!force && mt.last_ok && !memcmp(mt.res, mt.last, sizeof(mt.res)))
		goto out;
	mt_write(mt.res);
out:
	mutex_unlock(&mt_lock);
	return clamp(interval_ms, 10, 1000);
}

/* the proven PQ memory layout, read only; NULL when it is, else what differs */
static const char *mt_layout_check(void)
{
	u32 a = 0, s = 0;
	int k;

	if (KDrv_XC_VR_ReadByte(VR_TMO_MODE) & VR_TMO_BIT)
		return "TMO customer mode already on";
	for (k = 0; k < VR_DESC_LEN; k++)
		if (KDrv_XC_VR_ReadByte(VR_TMO_DESC + k))
			return "TMO block descriptor in use";
	if (!(KDrv_XC_VR_ReadByte(VR_3DLUT_MODE) & VR_3DLUT_BIT))
		return "no 3D LUT customer block";
	for (k = 3; k >= 0; k--)
		a = a << 8 | KDrv_XC_VR_ReadByte(VR_3DLUT_DESC + k);
	for (k = 1; k >= 0; k--)
		s = s << 8 | KDrv_XC_VR_ReadByte(VR_3DLUT_DESC + 4 + k);
	if (a != VR_3DLUT_AT || s != VR_3DLUT_SIZE)
		return "3D LUT block elsewhere";
	for (k = 0; k < VR_TAIL_LEN; k++)
		if (KDrv_XC_VR_ReadByte(VR_TAIL + k))
			return "VR tail in use";
	return NULL;
}

static int mt_pm(struct notifier_block *nb, unsigned long ev, void *unused)
{
	mutex_lock(&mt_lock);
	if (ev == PM_SUSPEND_PREPARE || ev == PM_HIBERNATION_PREPARE) {
		mt.paused = 1;
		mt_restore("suspend");
		mt.have_h = 0;
	} else if (ev == PM_POST_SUSPEND || ev == PM_POST_HIBERNATION) {
		mt.paused = 0;
		mt.last_handle_try = 0;
	}
	mutex_unlock(&mt_lock);
	return NOTIFY_OK;
}

static struct notifier_block mt_pm_nb = { .notifier_call = mt_pm };

static int mt_thread(void *arg)
{
	set_freezable();
	while (!kthread_should_stop()) {
		int ms = mt_tick();

		schedule_timeout_interruptible(msecs_to_jiffies(ms));
		try_to_freeze();
	}
	return 0;
}

/* ---- sysfs: /sys/kernel/lumen_port/pq ---- */
static ssize_t state_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	int n = 0;

	mutex_lock(&mt_lock);
	n += sysfs_emit_at(buf, n, "bound %d layout %s handle %s0x%x hdr_type %d hdr10_type %d paused %d dead %d refused %d\n",
			   mt.bound, mt.layout ? mt.layout : "proven", mt.have_h ? "" : "none:", mt.h, (int)mt.hdr_type,
			   hdr10_type, mt.paused, mt.dead, mt.refused);
	n += sysfs_emit_at(buf, n, "ticks %u runs %u writes %u write_err %u restores %u restore_err %u hist_ok %u hist_err %u meta %u meta_err %u handle_err %u api_err %u bad_curve %u last_err %d\n",
			   mt.ticks, mt.runs, mt.writes, mt.write_err, mt.restores, mt.restore_err, mt.hist_ok, mt.hist_err,
			   mt.meta_reads, mt.meta_err, mt.handle_err, mt.api_err, mt.bad_curve, mt.last_err);
	if (mt.bound)
		n = mt_pq_show(buf, n);
	mutex_unlock(&mt_lock);
	return n;
}

static ssize_t vr_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	int n;

	mutex_lock(&mt_lock);
	n = mt_pq_vr_show(buf, 0);
	mutex_unlock(&mt_lock);
	return n;
}

static ssize_t vr_store(struct kobject *k, struct kobj_attribute *a, const char *buf, size_t len)
{
	u32 off, n;

	if (sscanf(buf, "%x %x", &off, &n) != 2)
		return -EINVAL;
	mutex_lock(&mt_lock);
	mt_pq_vr_set(off, n);
	mutex_unlock(&mt_lock);
	return len;
}

static struct kobj_attribute a_state = __ATTR_RO(state);
static struct kobj_attribute a_vr = __ATTR(vr, 0644, vr_show, vr_store);
static struct attribute *mt_attrs[] = { &a_state.attr, &a_vr.attr, NULL };
static const struct attribute_group mt_group = { .attrs = mt_attrs };

int lp_bindings_sysfs(struct kobject *dir)
{
	mt.kobj = kobject_create_and_add("pq", dir);
	if (!mt.kobj)
		return -ENOMEM;
	return sysfs_create_group(mt.kobj, &mt_group);
}

int lp_bindings_init(void)
{
	int r;

	mt.lut = kzalloc(sizeof(*mt.lut), GFP_KERNEL);
	if (!mt.lut)
		return -ENOMEM;
	mt.layout = mt_layout_check();
	if (mt.layout) {
		pr_info("lumen_port: mt9681 PQ memory is not the proven layout (%s): %s not bound\n", mt.layout,
			LP_STAGE_PQ_TMO_LUT);
		return 0;
	}
	r = register_pm_notifier(&mt_pm_nb);
	if (r)
		goto err;
	mt.task = kthread_run(mt_thread, NULL, "lumen_port_pq");
	if (IS_ERR(mt.task)) {
		r = PTR_ERR(mt.task);
		mt.task = NULL;
		unregister_pm_notifier(&mt_pm_nb);
		goto err;
	}
	lp_core_bind(LP_STAGE_PQ_TMO_LUT);
	mt.bound = 1;
	pr_info("lumen_port: mt9681 picture path bound: %s (customer TMO in memory only, stock back on leave)\n",
		LP_STAGE_PQ_TMO_LUT);
	return 0;
err:
	kfree(mt.lut);
	mt.lut = NULL;
	return r;
}

void lp_bindings_exit(void)
{
	if (mt.kobj) {
		kobject_put(mt.kobj);
		mt.kobj = NULL;
	}
	if (mt.bound) {
		kthread_stop(mt.task);
		unregister_pm_notifier(&mt_pm_nb);
		mutex_lock(&mt_lock);
		mt_restore("unload");
		mutex_unlock(&mt_lock);
		mt_pq_free();
		mt.bound = 0;
	}
	kfree(mt.lut);
	mt.lut = NULL;
}

MODULE_SOFTDEP("pre: mik utpa2k kdrv_xc");
