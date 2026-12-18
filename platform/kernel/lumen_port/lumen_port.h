/* SPDX-License-Identifier: GPL-2.0 */
/*
 * lumen_port.h: the API of the Lumen kernel hub (lumen_port.ko), version 1.
 *
 * One hub module per stock kernel build is the ONLY Lumen code that hooks a vendor driver (picture pipeline / PQ and
 * HDR curves, audio output, HDMI RX / EDID, CEC, display modes). Each vendor path is bound once, by the hub. Feature
 * modules (Lumen HDR and later ones) never touch a vendor driver: they register a handler for a named STAGE and the
 * hub calls them as a CHAIN whenever that stage's value is computed.
 *
 * Chain rule (every stage, no exceptions, no single owner):
 *   value_0 = the stock value the vendor path would use (stock curve, stock EDID, stock on/off state, ...)
 *   value_k = handler_k(value_{k-1})          handlers in order (priority ascending, then install order)
 *   the hub hands value_n to the vendor path once.
 * A handler sees the result of every handler before it and returns either LUMEN_PORT_PASS (its input goes on
 * unchanged) or LUMEN_PORT_SET (its output buffer, pre-filled with a copy of the input, is the new value). On/off
 * stages are chains too: the value is the state so far, each handler may keep or change it. A handler that fails
 * (negative return, or a value of the wrong size) is treated as PASS and counted in its faults; after
 * LUMEN_PORT_MAX_FAULTS faults in a row it is skipped until it registers again. With no handler, or when every
 * handler passes, the hub leaves the stock path untouched (it does not even write the stock value back).
 *
 * Versioning: the API major is part of every exported symbol name (lumen_port_v1_*), so a feature module built
 * against API N is refused by insmod ("Unknown symbol") on a hub of another major, before any of its code runs. The
 * symbols are also CRC-versioned (CONFIG_MODVERSIONS): a change of a structure below without a major bump makes
 * insmod refuse old clients ("disagrees about version of symbol"). Within one major the hub checks api/size of
 * the handler at run time; minor versions only append stages and fields.
 * On 5.x kernels the symbols live in the LUMEN_PORT namespace: a client must say MODULE_IMPORT_NS(LUMEN_PORT).
 */
#ifndef LUMEN_PORT_H
#define LUMEN_PORT_H

#define LUMEN_PORT_API		1
#define LUMEN_PORT_API_MINOR	1	/* 1.1: the semantics and facts of pq.tmo_lut (struct lumen_port_pq_info) */
#define LUMEN_PORT_ABI		((LUMEN_PORT_API << 16) | LUMEN_PORT_API_MINOR)

#define LUMEN_PORT_PASS		0	/* keep the input value */
#define LUMEN_PORT_SET		1	/* out holds the new value */
#define LUMEN_PORT_MAX_FAULTS	3
#define LUMEN_PORT_MAX_HANDLERS	8	/* per stage */

/* value kinds */
#define LP_BOOL		1	/* on/off state: num = 0 or 1 */
#define LP_S32		2	/* one number: num */
#define LP_BLOB		3	/* fixed-size buffer of the stage: data[size] */

/*
 * Stage names (the universal list; a hub binds the stages its kernel + vendor driver set has, register() of a
 * stage this hub does not bind fails with -ENOENT, and lumen_port_v1_stage_kind() tells which are bound).
 */
#define LP_STAGE_PQ_TMO_LUT	"pq.tmo_lut"	/* LP_BLOB 256 x u32: HDR10 tone curve the PQ uses (Lumen HDR) */
#define LP_STAGE_PQ_HDR_ACTIVE	"pq.hdr_active"	/* LP_BOOL: customer TMO path on (stock: off) */
#define LP_STAGE_PQ_3DLUT	"pq.3dlut"	/* LP_BLOB: colour 3D LUT (ip16) */
#define LP_STAGE_AUDIO_LAYOUT	"audio.pcm_layout" /* LP_BLOB: output channel map (multichannel PCM) */
#define LP_STAGE_AUDIO_PASSTHRU	"audio.passthrough" /* LP_BOOL */
#define LP_STAGE_HDMIRX_EDID	"hdmirx.edid"	/* LP_BLOB 256/512 B: EDID the HDMI RX port publishes */
#define LP_STAGE_CEC_RX		"cec.rx"	/* LP_BLOB: one received frame; a handler may rewrite or drop (size 0) */
#define LP_STAGE_DISP_3D	"disp.3d"	/* LP_BOOL: 3D output mode */
#define LP_STAGE_DISP_BLACK	"disp.black_frame" /* LP_BOOL: full frame to black */
#define LP_STAGE_SELFTEST_BOOL	"selftest.bool"	/* LP_BOOL, no vendor path: hub self test */
#define LP_STAGE_SELFTEST_BLOB	"selftest.blob"	/* LP_BLOB 16 B, no vendor path: hub self test */

/*
 * pq.tmo_lut (API 1.1): the 256-point tone curve the picture path uses for HDR10 video.
 *   value  LP_BLOB of LP_PQ_POINTS u32: point i is the output code (0..1023, 10-bit gamma 2.2 relative to the panel
 *          peak) for the input PQ code 4 * i. All zero = the stock value: the vendor's own tone mapping, nothing
 *          written. The binding clamps codes above LP_PQ_MAX_CODE and never writes a decreasing curve (stock then).
 *   flags  LP_PQ_HDR10 while the main video window shows HDR10
 *   info   struct lumen_port_pq_info, read only, valid for the call
 * The binding runs the chain once per tick of its picture worker, only while the stage has a handler, and hands the
 * final value to the vendor path only on HDR10: a final value equal to the stock value puts the vendor curve back
 * byte for byte, one equal to the value written last writes nothing (a handler returns the same curve again when no
 * rewrite is due). After LP_PQ_MAX_REFUSED refused writes in a row the binding writes nothing (info.refused) until the
 * stage's handler set changes. Histogram, luma statistics and metadata are read only on HDR10 ticks.
 */
#define LP_PQ_POINTS		256
#define LP_PQ_MAX_CODE		1023
#define LP_PQ_MAX_BINS		64
#define LP_PQ_MAX_REFUSED	5
#define LP_PQ_HDR10		0x1	/* ctx->flags of pq.tmo_lut */

struct lumen_port_pq_info {
	unsigned int size;		/* sizeof(struct lumen_port_pq_info) of the hub (later minors append fields) */
	unsigned int hdr_type;		/* the HDR type the display driver reports for the main window, raw */
	int hdr10;			/* 1: that type is HDR10 on this kernel + driver set (ctx->flags LP_PQ_HDR10 too) */
	unsigned int dt_ms;		/* since the previous chain run of the stage */
	int hist_ok;			/* hist holds this tick's luma histogram (bins over the 10-bit PQ code range) */
	unsigned int bins;
	unsigned int hist[LP_PQ_MAX_BINS];
	int luma_ok;			/* this tick's luma statistics */
	unsigned int luma_bits, luma_min, luma_max;
	int luma_avg;
	int meta_new;			/* the stream's static metadata was read on this tick (meta_ok: the read worked) */
	int meta_ok;
	unsigned int max_cll, max_fall;	/* CTA-861.3 content light level, nits */
	unsigned int max_lum, min_lum;	/* ST 2086 mastering display: 0.0001 nit units (decoder), 1 nit units (HDMI) */
	unsigned int master_flag, cll_flag;
	int written;			/* the last final value different from stock reached the vendor path */
	int pq_active;			/* the vendor path uses the chain's curve now */
	int refused;			/* the vendor path refused writes: nothing is written until the handler set changes */
};

struct lumen_port_value {
	unsigned int kind;	/* LP_* */
	unsigned int size;	/* LP_BLOB: valid bytes in data (a CEC handler may shrink it); else 0 */
	long long num;		/* LP_BOOL / LP_S32 */
	void *data;		/* LP_BLOB: buffer of the stage's size; NULL otherwise */
};

struct lumen_port_ctx {
	const char *stage;
	unsigned long long run;	/* run counter of this stage */
	unsigned int flags;	/* stage specific (pq: bit0 HDR10 signal, bit1 HLG ...) */
	const void *info;	/* stage specific read-only facts (pq: stream MaxCLL/mastering, histogram) */
};

typedef int (*lumen_port_fn)(void *priv, const struct lumen_port_ctx *ctx,
			     const struct lumen_port_value *in, struct lumen_port_value *out);

struct lumen_port_handler {
	unsigned int abi;	/* LUMEN_PORT_ABI the client was built with */
	unsigned int size;	/* sizeof(struct lumen_port_handler) */
	const char *stage;	/* LP_STAGE_* */
	int priority;		/* declared by the feature module: lower runs earlier; ties by install order */
	lumen_port_fn fn;
	void *priv;
	void *owner;		/* THIS_MODULE of the client */
	const char *name;	/* short handler name shown in the order list */
};

struct lumen_port_reg;	/* opaque registration handle */

/* register: 0 or -errno (-EPROTO abi, -ENOENT stage not bound here, -EINVAL bad handler, -ENOSPC stage full) */
int lumen_port_v1_register(const struct lumen_port_handler *h, struct lumen_port_reg **out);
/* unregister: returns when no call of this handler is running and none will start; safe from module_exit */
void lumen_port_v1_unregister(struct lumen_port_reg *r);
/* LP_* kind of a stage this hub binds (size of a blob in *size), or 0 when not bound */
unsigned int lumen_port_v1_stage_kind(const char *stage, unsigned int *size);

#define lumen_port_register	lumen_port_v1_register
#define lumen_port_unregister	lumen_port_v1_unregister
#define lumen_port_stage_kind	lumen_port_v1_stage_kind

#endif
