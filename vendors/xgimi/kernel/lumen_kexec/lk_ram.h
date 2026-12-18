/* SPDX-License-Identifier: GPL-2.0 */
/*
 * lk_ram.h: the RAM log of lumen_kexec v3. Shared, unchanged, by the module (lk_main.c, __KERNEL__) and the host test
 * (test/ram_test.c), so the format the device writes and reads is the one the test exercises.
 *
 * Where: LK_RAM_PHYS = MI_TSP_SECT_BUF of the Play 6 MI memory map (MBOOT env MI_TSP_SECT_BUF_ADR=0x25310000 on MIU0,
 * LEN 0x400000; MIU0 starts at physical 0x20000000, as MI_PM51_MEM 0x24810000 = PM51_ADDR 0x44810000). It is DRAM
 * outside both System RAM ranges of the stock kernel (20200000-423fffff, 49c00000-7dbfffff), outside PM51, the boot
 * logo, the boot loader's own memory and OP-TEE; it is the section buffer of the DTV demultiplexer, idle on a projector.
 * A warm restart keeps DRAM content, so the next stock start can read what the kexec'd kernel left there.
 *
 * Layout: 8 slots of 512 KiB. Slot = 64-byte header + text (the kernel log as kmsg_dump_get_buffer gives it).
 *   0 OLD    the old (stock) kernel, written right before prepare and again right before the jump
 *   1 LOAD   the new kernel, when the probe loads this module (ramlog=1)
 *   2 PROBE1 the probe's first snapshot (ramsnap)
 *   3 PROBE  the probe's later snapshots (each overwrites the last)
 *   4 A, 5 B periodic snapshots every 0.5 s, alternating (a reset in the middle of one write leaves the other whole)
 *   6 FINAL  kmsg dumper (panic, oops, emergency restart, restart, halt, power off) and the power-off hook
 *   7 CANARY a fixed pattern the old kernel writes before the jump: tells "RAM kept" from "nothing was written"
 * Write order of a record: header zeroed, text, then the header with its CRCs (a torn write never looks valid).
 */
#ifndef LK_RAM_H
#define LK_RAM_H

#ifdef __KERNEL__
#include <linux/types.h>
#include <linux/string.h>
#include <linux/kernel.h>
#else
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <stdio.h>
#endif

#define LK_RAM_PHYS 0x45310000UL
#define LK_RAM_SIZE 0x400000UL
#define LK_RAM_NSLOT 8
#define LK_RAM_SLOT (LK_RAM_SIZE / LK_RAM_NSLOT)
#define LK_RAM_HDR 64
#define LK_RAM_TEXT (LK_RAM_SLOT - LK_RAM_HDR)
#define LK_RAM_MAGIC0 0x52584b4cU	/* "LKXR" */
#define LK_RAM_MAGIC1 0x33304d41U	/* "AM03" */

enum { LK_SLOT_OLD, LK_SLOT_LOAD, LK_SLOT_PROBE1, LK_SLOT_PROBE, LK_SLOT_A, LK_SLOT_B, LK_SLOT_FINAL, LK_SLOT_CANARY };

/* reasons; LK_R_KMSG + enum kmsg_dump_reason of 4.19 (1 panic, 2 oops, 3 emerg, 4 restart, 5 halt, 6 poweroff) */
enum { LK_R_PERIODIC = 0, LK_R_LOAD = 1, LK_R_PROBE = 2, LK_R_PREPARE = 3, LK_R_JUMP = 4, LK_R_KMSG = 10,
	LK_R_POWEROFF_HOOK = 20 };

struct lk_ram_hdr {
	uint32_t magic0, magic1;
	uint32_t slot;		/* LK_SLOT_* it was written to */
	uint32_t seq;		/* record number of the writing kernel */
	uint32_t reason;	/* LK_R_* */
	uint32_t uptime_ms;	/* of the writing kernel */
	uint32_t len;		/* text bytes after the header */
	uint32_t crc;		/* lk_crc of the text */
	uint32_t tag;		/* per loaded module, tells two writers apart */
	uint32_t hcrc;		/* lk_crc of this header with hcrc = 0 */
	char note[24];		/* NUL terminated */
};

/* zlib CRC-32 (reflected 0xEDB88320, init and final xor ~0); the kernel side uses crc32_le, the host its own */
static uint32_t lk_crc(const void *p, size_t n);

static inline const char *lk_slot_name(uint32_t s)
{
	static const char *const n[LK_RAM_NSLOT] = { "old", "load", "probe1", "probe", "A", "B", "final", "canary" };

	return s < LK_RAM_NSLOT ? n[s] : "?";
}

static inline const char *lk_reason_name(uint32_t r)
{
	switch (r) {
	case LK_R_PERIODIC: return "periodic";
	case LK_R_LOAD: return "module loaded in the new kernel";
	case LK_R_PROBE: return "probe snapshot";
	case LK_R_PREPARE: return "old kernel before prepare";
	case LK_R_JUMP: return "old kernel at the jump";
	case LK_R_KMSG + 1: return "kmsg dump: PANIC";
	case LK_R_KMSG + 2: return "kmsg dump: OOPS";
	case LK_R_KMSG + 3: return "kmsg dump: EMERGENCY RESTART";
	case LK_R_KMSG + 4: return "kmsg dump: RESTART";
	case LK_R_KMSG + 5: return "kmsg dump: HALT";
	case LK_R_KMSG + 6: return "kmsg dump: POWER OFF";
	case LK_R_POWEROFF_HOOK: return "power off turned into restart";
	default: return "unknown";
	}
}

static inline void lk_hdr_fill(struct lk_ram_hdr *h, uint32_t slot, uint32_t seq, uint32_t reason, uint32_t up,
			       const char *text, uint32_t len, uint32_t tag, const char *note)
{
	size_t i;

	memset(h, 0, sizeof(*h));
	h->magic0 = LK_RAM_MAGIC0;
	h->magic1 = LK_RAM_MAGIC1;
	h->slot = slot;
	h->seq = seq;
	h->reason = reason;
	h->uptime_ms = up;
	h->len = len;
	h->crc = lk_crc(text, len);
	h->tag = tag;
	for (i = 0; note && note[i] && i < sizeof(h->note) - 1; i++)
		h->note[i] = note[i] == '\n' ? ' ' : note[i];
	h->hcrc = lk_crc(h, sizeof(*h));
}

/* 1: the header is whole and belongs to slot s */
static inline int lk_hdr_ok(const struct lk_ram_hdr *h, uint32_t s)
{
	struct lk_ram_hdr c = *h;

	c.hcrc = 0;
	return h->magic0 == LK_RAM_MAGIC0 && h->magic1 == LK_RAM_MAGIC1 && h->slot == s && h->len <= LK_RAM_TEXT &&
		lk_crc(&c, sizeof(c)) == h->hcrc && h->note[sizeof(h->note) - 1] == 0;
}

/* word i of the canary (a fixed, non-repeating pattern; no division, no tables) */
static inline uint32_t lk_canary(uint32_t i)
{
	uint32_t x = i * 0x9e3779b1U + 0x4c4b5833U;

	x ^= x >> 16;
	x *= 0x85ebca6bU;
	x ^= x >> 13;
	x *= 0xc2b2ae35U;
	return x ^ (x >> 16);
}

static inline int lk_popcount(uint32_t x)
{
	int n = 0;

	while (x) {
		x &= x - 1;
		n++;
	}
	return n;
}

/* compares n words with the canary; *bad words differ, *bits bits flipped, *first the first bad word (or n) */
static inline void lk_canary_check(const uint32_t *w, uint32_t n, uint32_t *bad, uint32_t *bits, uint32_t *first)
{
	uint32_t i;

	*bad = *bits = 0;
	*first = n;
	for (i = 0; i < n; i++)
		if (w[i] != lk_canary(i)) {
			if (*first == n)
				*first = i;
			(*bad)++;
			*bits += lk_popcount(w[i] ^ lk_canary(i));
		}
}

/* the report line of one slot (the module's ramread and the host test print the same) */
static inline int lk_hdr_line(char *out, size_t cap, uint32_t s, const struct lk_ram_hdr *h, int hdr_ok, int crc_ok)
{
	if (!hdr_ok)
		return snprintf(out, cap, "=== slot %u %s: no record (first words %08x %08x %08x %08x)\n", s,
				lk_slot_name(s), h->magic0, h->magic1, h->slot, h->seq);
	return snprintf(out, cap, "=== slot %u %s: seq %u, %s, uptime %u.%03u s, %u bytes, text crc %s, tag %08x, "
			"note \"%s\"\n", s, lk_slot_name(s), h->seq, lk_reason_name(h->reason), h->uptime_ms / 1000,
			h->uptime_ms % 1000, h->len, crc_ok ? "ok" : "BAD", h->tag, h->note);
}

#endif
