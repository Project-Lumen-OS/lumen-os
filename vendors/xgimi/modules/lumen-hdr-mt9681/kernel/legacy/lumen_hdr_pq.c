// SPDX-License-Identifier: GPL-2.0
/*
 * TMO customer mode of the stock PQ, in memory only (see lumen_hdr_pq.h and the design notes).
 * Every access goes through exported, CRC-checked calls of the stock drivers:
 * kdrv_xc.ko KDrv_XC_VR_ReadByte/WriteByte (bounds-checked VR bytes) and utpa2k.ko
 * MApi_XC_HDR_Control (the CFD update mik.ko itself sends after a customer block write).
 *
 * The X50 PQ bin provisions a customer block for one IP only (3D LUT, ip 16: VR 0x8000 + 0x7328);
 * the TMO slot (descriptor at VR 0x2e0) is all zero, so the stock driver would refuse the LUT even
 * with the mode bit set ("size"). While active the module therefore also points the TMO descriptor
 * at a block in the unused VR tail (0xf800, beyond every table and the 3D LUT block, checked zero
 * before use) and on leave puts mode bit, descriptor and block bytes back exactly as read.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kallsyms.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/sysfs.h>
#include <linux/build_bug.h>
#include "lumen_hdr_pq.h"

extern u8 KDrv_XC_VR_ReadByte(u32 addr);
extern void KDrv_XC_VR_WriteByte(u32 addr, u8 val);
extern u32 MApi_XC_HDR_Control(u32 type, void *param);

#define PQ_WIN_MAIN		0
#define PQ_IP_TMO		11	/* EN_PQ_XC_CUSTOMER_IP mik.ko passes for the TMO LUT */
#define VR_TMO_MODE		0x2a1	/* u32IPModeAddress[0][11] (utpa2k .data, kdrv_xc .rodata) */
#define VR_TMO_BIT		0x02	/* u8IPModeAddressMask[0][11] */
#define VR_TMO_PARAM		0x2e0	/* u32IPParameterAddress[0][11]: u32 VR offset of the block */
#define VR_TMO_SIZE		0x2e4	/* u32IPParameterSize[0][11]: u16 block size */
#define TMO_BLOCK		0x608	/* 256-point block of mik.ko _MI_DISP_SetHdrTmo1DLut256P */
#define TMO_AREA		0xf800	/* our block when the slot is unprovisioned (VR size 0x10000) */
#define VR_DESC_LEN		6	/* u32 block offset + u16 size */
#define XC_HDR_CTRL_CFD		9
#define CFD_CTRL_UPDATE_CUS_IP	0x2c
#define XC_RET_OK		1

/* MApi_XC_HDR_Control(9, ...) argument, byte for byte as mik.ko builds it */
struct cfd_cus_ip { u32 version; u32 length; u8 win; u32 ip; } __packed;
struct cfd_ctrl { u32 type; void *param; u32 param_len; u16 err; } __packed;
static_assert(sizeof(struct cfd_cus_ip) == 0xd);
static_assert(sizeof(struct cfd_ctrl) == 0x12);

/* addresses from /proc/kallsyms, read only, each accepted only if sprint_symbol() names it exactly */
static unsigned long tmo_type_addr;	/* kdrv_xc _enTmoCustomizeType: restore proof */
static unsigned long vr_client_addr;	/* kdrv_xc _VR_client {pa, va, size}: VR size for the dump */
module_param(tmo_type_addr, ulong, 0444);
module_param(vr_client_addr, ulong, 0444);
static u32 vr_dump_off, vr_dump_len;

static struct {
	int active, set_bit, provisioned, type_before, type_ok;
	u8 mode_before;
	u8 desc[VR_DESC_LEN];	/* descriptor bytes as read before entering */
	u32 param;		/* block in use while active */
	u16 size;
	u8 *saved;		/* block bytes as read before entering */
	u32 enters, leaves, reasserts, errors;
	int last;
} pq = { .type_before = -1, .type_ok = -1 };

static u32 vr_get(u32 a, int n)
{
	u32 v = 0;

	while (n--)
		v = v << 8 | KDrv_XC_VR_ReadByte(a + n);
	return v;
}

static void vr_put(u32 a, u32 v, int n)
{
	int k;

	for (k = 0; k < n; k++, v >>= 8)
		KDrv_XC_VR_WriteByte(a + k, v & 0xff);
}

static int sym_is(unsigned long addr, const char *name)
{
	char sym[KSYM_SYMBOL_LEN];
	size_t n = strlen(name);
	int ok;

	if (!addr)
		return 0;
	sprint_symbol(sym, addr);
	ok = !strncmp(sym, name, n) && !strncmp(sym + n, "+0x0/", 5) && strstr(sym, " [kdrv_xc]");
	pr_info("lumen_hdr: address of %s %s: %s\n", name, ok ? "accepted" : "rejected", sym);
	return ok;
}

static int tmo_type(void)
{
	if (pq.type_ok < 0)
		pq.type_ok = sym_is(tmo_type_addr, "_enTmoCustomizeType");
	return pq.type_ok ? (int)READ_ONCE(*(u32 *)tmo_type_addr) : -1;
}

static int vr_client_ok = -1;

static u32 vr_size(void)
{
	if (vr_client_ok < 0)
		vr_client_ok = sym_is(vr_client_addr, "_VR_client");
	return vr_client_ok ? READ_ONCE(*(u32 *)(vr_client_addr + 0x10)) : 0;
}

void lh_pq_read(struct lh_pq_info *i)
{
	int k;

	i->mode = KDrv_XC_VR_ReadByte(VR_TMO_MODE);
	i->param = vr_get(VR_TMO_PARAM, 4);
	i->size = vr_get(VR_TMO_SIZE, 2);
	for (k = 0; k < (int)sizeof(i->head); k++)
		i->head[k] = KDrv_XC_VR_ReadByte(i->param + k);
	i->type = tmo_type();
}

int lh_pq_active(void)
{
	return pq.active;
}

static int pq_fail(int r, const char *what)
{
	pq.errors++;
	pq.last = r;
	pr_warn("lumen_hdr: TMO customer mode %s failed (%d)\n", what, r);
	return r;
}

static int vr_area_ok(u32 a, u32 len)
{
	u32 sz = vr_size(), k;
	u8 b;

	if (sz)
		return a + len <= sz;
	/* VR size unknown: KDrv_XC_VR_WriteByte drops bytes past the end, so probe the last one */
	b = KDrv_XC_VR_ReadByte(a + len - 1);
	KDrv_XC_VR_WriteByte(a + len - 1, b ^ 0x5a);
	k = KDrv_XC_VR_ReadByte(a + len - 1) == (b ^ 0x5a);
	KDrv_XC_VR_WriteByte(a + len - 1, b);
	return k;
}

static void save_free(void)
{
	kfree(pq.saved);
	pq.saved = NULL;
}

int lh_pq_enter(void)
{
	struct lh_pq_info i;
	int k;

	if (pq.active)
		return 0;
	lh_pq_read(&i);
	for (k = 0; k < VR_DESC_LEN; k++)
		pq.desc[k] = KDrv_XC_VR_ReadByte(VR_TMO_PARAM + k);
	if (!i.param && !i.size) {
		/* slot not provisioned by the PQ bin: our block in the unused VR tail */
		pq.provisioned = 1;
		pq.param = TMO_AREA;
	} else if (i.size >= TMO_BLOCK && i.param >= 0x300) {
		pq.provisioned = 0;
		pq.param = i.param;
	} else {
		return pq_fail(-EINVAL, "enter (unexpected TMO descriptor)");
	}
	pq.size = TMO_BLOCK;
	if (!vr_area_ok(pq.param, pq.size))
		return pq_fail(-ERANGE, "enter (block outside VR)");
	pq.saved = kmalloc(pq.size, GFP_KERNEL);
	if (!pq.saved)
		return pq_fail(-ENOMEM, "enter");
	for (k = 0; k < pq.size; k++) {
		pq.saved[k] = KDrv_XC_VR_ReadByte(pq.param + k);
		if (pq.provisioned && pq.saved[k]) {
			save_free();
			return pq_fail(-EBUSY, "enter (VR tail in use)");
		}
	}
	pq.mode_before = i.mode;
	pq.type_before = i.type;
	if (pq.provisioned) {
		vr_put(VR_TMO_PARAM, pq.param, 4);
		vr_put(VR_TMO_SIZE, pq.size, 2);
	}
	pq.set_bit = !(i.mode & VR_TMO_BIT);
	if (pq.set_bit)
		KDrv_XC_VR_WriteByte(VR_TMO_MODE, KDrv_XC_VR_ReadByte(VR_TMO_MODE) | VR_TMO_BIT);
	pq.active = 1;
	pq.enters++;
	lh_pq_read(&i);
	if (!(i.mode & VR_TMO_BIT) || i.param != pq.param || i.size != pq.size) {
		lh_pq_leave();
		return pq_fail(-EIO, "enter (VR did not take the values)");
	}
	pr_info("lumen_hdr: TMO customer mode on: mode 0x%02x->0x%02x desc %6ph -> block 0x%x size 0x%x%s, type %d\n",
		pq.mode_before, i.mode, pq.desc, pq.param, pq.size, pq.provisioned ? " (provisioned)" : "", i.type);
	return 0;
}

/* every tick while active: 1 when the PQ had dropped our bit or descriptor and they were set again */
int lh_pq_keep(void)
{
	u8 m;
	int r = 0;

	if (!pq.active)
		return 0;
	if (pq.provisioned && (vr_get(VR_TMO_PARAM, 4) != pq.param || vr_get(VR_TMO_SIZE, 2) != pq.size)) {
		vr_put(VR_TMO_PARAM, pq.param, 4);
		vr_put(VR_TMO_SIZE, pq.size, 2);
		r = 1;
	}
	m = KDrv_XC_VR_ReadByte(VR_TMO_MODE);
	if (!(m & VR_TMO_BIT)) {
		KDrv_XC_VR_WriteByte(VR_TMO_MODE, m | VR_TMO_BIT);
		r = 1;
	}
	pq.reasserts += r;
	return r;
}

static int cfd_update(void)
{
	struct cfd_cus_ip ip = { .version = 1, .length = sizeof(ip), .win = PQ_WIN_MAIN, .ip = PQ_IP_TMO };
	struct cfd_ctrl ctl = { .type = CFD_CTRL_UPDATE_CUS_IP, .param = &ip, .param_len = sizeof(ip) };

	return MApi_XC_HDR_Control(XC_HDR_CTRL_CFD, &ctl) == XC_RET_OK ? 0 : -EREMOTEIO;
}

static void bytes_back(void)
{
	int k;

	for (k = 0; k < pq.size; k++)
		KDrv_XC_VR_WriteByte(pq.param + k, pq.saved[k]);
	for (k = 0; k < VR_DESC_LEN; k++)
		KDrv_XC_VR_WriteByte(VR_TMO_PARAM + k, pq.desc[k]);
}

/*
 * Bit clear before (this firmware): bit back first, then the CFD update (kdrv_xc sees no customer
 * mode, stops reading the block, TMO type back to the HDR default), then block and descriptor bytes.
 * Bit set before: bytes first, then the update re-reads the stock block.
 */
int lh_pq_leave(void)
{
	int r;
	u8 m;

	if (!pq.active)
		return 0;
	if (pq.mode_before & VR_TMO_BIT) {
		bytes_back();
		r = cfd_update();
	} else {
		m = KDrv_XC_VR_ReadByte(VR_TMO_MODE);
		KDrv_XC_VR_WriteByte(VR_TMO_MODE, m & ~VR_TMO_BIT);
		r = cfd_update();
		bytes_back();
	}
	pq.active = 0;
	pq.leaves++;
	save_free();
	if (r)
		pq_fail(r, "leave");
	pr_info("lumen_hdr: TMO customer mode off (%d): mode 0x%02x (before 0x%02x) desc 0x%x/0x%x type %d (before %d)\n",
		r, KDrv_XC_VR_ReadByte(VR_TMO_MODE), pq.mode_before, vr_get(VR_TMO_PARAM, 4),
		vr_get(VR_TMO_SIZE, 2), tmo_type(), pq.type_before);
	return r;
}

/* read-only hex dump of a VR window: echo "OFF LEN" > vr, cat vr */
int lh_pq_vr_set(u32 off, u32 len)
{
	vr_dump_off = off;
	vr_dump_len = min_t(u32, len, 1024);
	return 0;
}

int lh_pq_vr_show(char *buf, int n)
{
	u32 k;

	n += sysfs_emit_at(buf, n, "vr size 0x%x dump 0x%x+0x%x\n", vr_size(), vr_dump_off, vr_dump_len);
	for (k = 0; k < vr_dump_len; k++)
		n += sysfs_emit_at(buf, n, "%02x%s", KDrv_XC_VR_ReadByte(vr_dump_off + k), k % 32 == 31 ? "\n" : " ");
	n += sysfs_emit_at(buf, n, "\n");
	return n;
}

int lh_pq_show(char *buf, int n)
{
	struct lh_pq_info i;

	lh_pq_read(&i);
	n += sysfs_emit_at(buf, n, "mode 0x%02x tmo_bit %d block 0x%x size 0x%x head %8ph type %d\n",
			   i.mode, !!(i.mode & VR_TMO_BIT), i.param, i.size, i.head, i.type);
	n += sysfs_emit_at(buf, n, "active %d set_bit %d provisioned %d mode_before 0x%02x desc_before %6ph type_before %d enters %u leaves %u reasserts %u errors %u last %d\n",
			   pq.active, pq.set_bit, pq.provisioned, pq.mode_before, pq.desc, pq.type_before, pq.enters,
			   pq.leaves, pq.reasserts, pq.errors, pq.last);
	return n;
}

void lh_pq_free(void)
{
	save_free();
}
