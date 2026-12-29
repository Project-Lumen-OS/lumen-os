// SPDX-License-Identifier: GPL-2.0
/*
 * lumen_kexec: start another Linux kernel from the running stock kernel of the XGIMI Play 6 family (Linux 4.19.116+,
 * ARMv7, CONFIG_KEXEC off, no module signing), the way kernel_kexec() (kernel/kexec_core.c) and machine_kexec()
 * (arch/arm/kernel/machine_kexec.c) of Linux 4.19 do it, from a loadable module. Nothing is written to any storage.
 *
 * Use (as root):
 *   insmod lumen_kexec.ko probe=1
 *       prints what a start would use (placement of the kernel, CPUs, the live device tree, the kernel functions it
 *       found) and stays out: init returns -ECANCELED on purpose, so nothing is left loaded.
 *   insmod lumen_kexec.ko kernel=PATH [initrd=PATH] [dtb=PATH] [cmdline="..."] [append="..."]
 *          [prepare=devices|keepmmc|restart|none] [initrd_at=0x...] [dtb_at=0x...]
 *       reads the files, makes the device tree of the new kernel (the live one, or dtb=, with /chosen
 *       linux,initrd-start/-end of the new ramdisk and bootargs = cmdline=, else the current ones, plus append=) and
 *       the page list, prints the plan and the platform facts (below) and waits. rmmod drops it.
 *   echo 1 > /sys/module/lumen_kexec/parameters/offline     (optional, reversible: echo 0 brings them back)
 *       every secondary CPU goes offline (cpu_down), so their kernel messages can be saved before the start.
 *   echo 1 > /sys/module/lumen_kexec/parameters/start
 *       starts it and does not return: the secondaries go offline if they are not yet (on a refusal they come back
 *       and the write fails), then prepare (devices, the default: system_state RESTART, user mode helpers off and
 *       device shutdown, without the reboot notifiers: on the Play 6 they record a restart for XGIMI's boot loader;
 *       restart: reboot notifiers too, exactly kernel_kexec(); none), then soft_restart() into the relocation code
 *       (lk_reloc.S), which copies every page to its place with the MMU off and enters the new kernel with r0 = 0,
 *       r1 = the machine number the running kernel was started with (as machine_kexec()), r2 = its device tree.
 *       Nothing is printed after prepare (the console may be down).
 * After prepare there is no way back but a restart; the unit's own boot chain then starts the stock system again.
 *
 * Platform facts printed at load (MStar MT5889): the SMP operations in use, isPSCI and TEEINFO_TYPTE (they choose
 * how the stock kernel parks an offline CPU: PSCI CPU_OFF, the TEE core-off call, or a WFI loop in kernel memory
 * that waits for pen_release), the reboot notifiers, the boot CPU mode, node and property counts of both trees.
 * A secondary parked in that WFI loop wakes when a new kernel writes pen_release to bring it up, and returns into
 * the old kernel's idle task: boot the new kernel with maxcpus=1 until the parking is known.
 *
 * Placement: the stock kernel has no ARM_PATCH_PHYS_VIRT, so the new kernel (Image or zImage) goes where the running
 * one starts (physical address of _text). The ramdisk goes 16 MiB after the end of the larger of the two kernels, the
 * device tree 1 MiB after the ramdisk (both 1 MiB aligned, lowmem pages the running kernel knows); initrd_at= and
 * dtb_at= override. Source, list and control pages never lie inside a destination (lk_alloc).
 *
 * v3, the RAM log (lk_ram.h; nothing on storage, so it also works when the new kernel sees no eMMC):
 *   load + start (old kernel): right before prepare the old kernel's log goes to slot OLD, slots 1-6 are cleared and
 *       the canary written; right before the jump slot OLD again (with the messages of device_shutdown).
 *   insmod lumen_kexec.ko ramlog=1   (the new kernel; lkx_probe does it)
 *       slot LOAD at once, then a snapshot of the kernel log every 0.5 s into slots A/B for 600 s, a kmsg dumper for
 *       panic/oops/restart/power off into slot FINAL (the new command line has printk.always_kmsg_dump=1), and for
 *       the same 600 s a power off becomes a warm restart (pm_power_off hook, pm_power_off_prepare and the MStar PM
 *       power-off notifier set aside), so the log survives and the XGIMI logo shows instead of standby.
 *   echo WORD > /sys/module/lumen_kexec/parameters/ramsnap   snapshot now (slot PROBE1 the first time, then PROBE)
 *   insmod lumen_kexec.ko ramread=/data/local/tmp/lk/ram3.txt   (stock, after the restart)
 *       writes every slot it finds, with CRC checks and the canary count, to that file; init returns -ECANCELED.
 *   ram=0x... moves the area (refused when any page of it is System RAM).
 *
 * v4, the hardware watchdog (test 3 went to standby with the RAM log wiped). The SoC watchdog of the PM block (RIU bank
 * 0x3000, physical 0x1f006000: +0x00 byte 1 restarts the count, +0x08 bit 0 says the last reset came from it, +0x10 /
 * +0x14 the limit in 12 MHz ticks, low and high 16 bits, 0 = off; mach-mt5889 system.h REG_WDT_BASE, utpa2k
 * HAL_WDT_*) is armed by MBOOT and, on stock, set to 20 s and fed once a second by gmpf_main (libporting DrvWdt
 * through mik's MI_WDT). After the jump nobody fed it: it reset the SoC about 20 s later, and a reset without the
 * "boot-poweron" note that the reboot notifier recovery_sys_notify_reboot writes to misc makes MBOOT go to standby
 * (power cut, DRAM lost). No device of device_shutdown talks to the PM (the PM traffic is only in reboot notifiers).
 *   start (old kernel): when the watchdog is on, its limit becomes wdt= seconds (default 60, MBOOT's own boot limit)
 *       and the count restarts, before prepare and again right before the jump; when it is off it stays off.
 *   insmod lumen_kexec.ko ramlog=1 [wdt_feed=60]   (the new kernel)
 *       when the watchdog is on: limit 20 s (as gmpf sets it) and a restart of the count every 0.5 s for wdt_feed
 *       seconds, then the stock gmpf feeds it again (or it resets the SoC 20 s later). Works without the RAM log too.
 *   Every load prints "wdt <when>: limit ... ticks" (the script checks it before any start).
 *
 * v5, prepare=keepmmc (test 7: the eMMC stays alive across the jump). Stock device_shutdown() (kernel_110 c065c688 =
 * Linux 4.19 + cpufreq_suspend) reaches the eMMC only through the mmc card device: mmc_bus_shutdown() calls the mmc
 * block driver's shutdown (mmc_blk_shutdown: every queue of the card stopped after the requests in flight end) and
 * then the host's bus_ops->shutdown (mmc_shutdown -> _mmc_suspend: power-off notification or CMD5 sleep, then
 * mmc_power_off, which gates the FCIE clock); the mstar_mci platform driver has no .shutdown. A kernel started after
 * that finds a card it cannot wake without MBOOT, and the MStar eMMC driver answers its errors with panic().
 *   keepmmc = the same reverse walk of devices_kset as device_shutdown() (same locks, same runtime PM barrier, same
 *       class/bus/driver order), except that for every device on the mmc bus only the driver's shutdown runs: the
 *       queues stop, the card stays selected in its transfer state, powered and clocked, as MBOOT hands it to a kernel.
 *   At load (and with probe=1) every mmc card is listed ("keepmmc: card ..."); a start needs at least one card and
 *   mmc_blk_shutdown as the driver's shutdown of each, else the load is refused. Struct offsets are checked at build
 *   time against the stock kernel's own code (LK_OFF in lk_layout_check).
 *
 * v6, upll_on=1. The vendor ehci-hcd.ko (sha 560e749d, G0080 1.1.10 = G0058 1.7.116) switches the USB UPLL
 * off in its .shutdown when the last of its 4 controllers goes down (ehci_hcd_mstar_drv_shutdown 0xc710: PM byte
 * 0x1f022200 |= 2, "PM UPLL off") and on again only in resume (ehci_hcd_mstar_drv_resume_wrap 0xcac4: &= ~2, udelay
 * 800, "PM UPLL on"); its probe assumes the PLL on, as a chip reset + MBOOT leave it. Our device walk runs that
 * shutdown, so the new kernel's first vendor insmod (ehci-hcd) met a stopped PLL and froze there.
 *   load: the byte is mapped and read (printed "upll: ..."), nothing written;
 *   start: after the device walk, right before the jump, the resume sequence of the vendor driver, byte for byte: dsb
 *       st, read, dsb sy, and only when bit 1 is set: write the byte with bit 1 cleared, udelay(800); then read again.
 *       Nothing else is written there; the values go into the RAM log note of the jump.
 *
 * v7, utmi_on=1. The same driver powers the UTMI of two of its ports down in .shutdown and up again only in
 * resume: probe sets flag 0x10 (hcd +0x174) for Mstar-ehci-3 (UTMI 0x1f022900, the WiFi/BT bus) and Mstar-ehci-4 (UTMI
 * 0x1f023500) (0xc5c8-0xc620); shutdown of a flag port (0xc81c-0xc890): msleep(4), "UTMI partial power down",
 * UTMI[0] |= 0x04, UTMI[1] |= 0x7f, UTMI[0x20] &= ~0x40; resume_wrap (0xcb38-0xcbd4): UTMI[0x20] |= 0x40, UTMI[1] &=
 * 0x80, UTMI[0] &= ~0x04, UTMI[0x10] |= 0x02, udelay(10), then Titania3_series_start_ehc. Probe runs the same
 * start_ehc without that block: UTMI[0] bit 2 and UTMI[1] bits 0-6 stay set and the calibration poll (0x2a50, no
 * timeout) waits on a powered-down UTMI.
 *   load: each UTMI's bytes 0x00, 0x01, 0x10, 0x20 are read and printed ("utmi: ..."), nothing written;
 *   start: after the device walk and the UPLL step, for each of the two ports, only when UTMI[0] bit 2 is set (the
 *       shutdown's mark): the resume block byte for byte (dsb st, read, dsb sy, modify, write; 0x20, 0x01, 0x00, 0x10),
 *       then udelay(10). Nothing else is written; before/after go into the RAM log note of the jump.
 *
 * v8, optee_off=1. OP-TEE (3.2, the secure world) is not reset by a kexec: its cache of RPC shared memory
 * keeps cookies (struct tee_shm pointers) of the old kernel, and the first TEE session of the new kernel (keymaster)
 * met them: tee_shm_get_va failed, or an oops in optee_handle_rpc. Upstream fixed this
 * kexec bug with a .shutdown that calls optee_disable_shm_cache() (f25889f93184); the stock 4.19 driver has none. Its
 * struct optee is the static optee_svc (the 4.19 driver is not a platform driver; optee_driver_exit = optee_remove
 * calls optee_disable_shm_cache(optee_svc) the same way), invoke_fn at +8 = optee_smccc_smc or optee_smccc_hvc.
 *   load (and probe=1): the five names are looked up, optee_svc must be set (driver bound) and its invoke_fn one of
 *       the two stock conduits, else the load is refused; printed "optee load: ..."; nothing called.
 *   echo 1 > /sys/module/lumen_kexec/parameters/tee_off   (right after the load checks, while
 *       tee-supplicant and every TEE client still run) and, when not done yet, the first step of the offline/start:
 *       the stock optee_disable_shm_cache(optee_svc) (void: every cached cookie comes back from OP-TEE and is freed by
 *       tee_shm_free, until OP-TEE answers ENOTAVAIL); printed "optee: optee_disable_shm_cache(...) returned after N
 *       ms". BEFORE any CPU goes offline and before the device walk. On every refusal after it (CPUs stay online,
 *       offline=0, tee_off=0, rmmod) the stock optee_enable_shm_cache(optee_svc) puts the cache back.
 *
 * v9, mma_keep=1. The memory manager of the vendor (mma) tells OP-TEE which pages each buffer of the video hardware has,
 * and OP-TEE keeps that over a jump, also when the session is closed. A page that the old kernel had in such a buffer is
 * refused to every buffer of the new kernel ("failed to MAP res:0xffff0006"): small ones get by, the 161 MiB of the
 * video decoder never do. So every process with buffers has to end before the load, which gives them back. What is left
 * then is held by the kernel itself (xc_hse, the picture block), and the hardware may still write to it.
 *   load (and probe=1): the buffers that are still mapped are listed, and their pages go into the device tree of the new
 *       kernel as /memreserve/, so it never hands them out. More than LK_MMA_RUNS pieces, or one that lies where the
 *       new kernel, its ramdisk or its device tree goes, and the load is refused. Nothing is unmapped.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/moduleparam.h>
#include <linux/kallsyms.h>
#include <linux/fs.h>
#include <linux/mm.h>
#include <linux/highmem.h>
#include <linux/scatterlist.h>
#include <linux/slab.h>
#include <linux/vmalloc.h>
#include <linux/cpu.h>
#include <linux/cpumask.h>
#include <linux/sched.h>
#include <linux/libfdt.h>
#include <linux/sizes.h>
#include <linux/string.h>
#include <linux/notifier.h>
#include <linux/rwsem.h>
#include <linux/io.h>
#include <linux/kmsg_dump.h>
#include <linux/kthread.h>
#include <linux/delay.h>
#include <linux/crc32.h>
#include <linux/reboot.h>
#include <linux/pm.h>
#include <linux/jiffies.h>
#include <linux/mutex.h>
#include <linux/device.h>
#include <linux/pm_runtime.h>
#include <linux/mmc/card.h>
#include <linux/mmc/host.h>
#include <asm/memory.h>
#include <asm/system_misc.h>
#include "lk_ram.h"

#define LK "lumen_kexec: "
#define LK_MAX_FILE (64 * SZ_1M)
#define LK_ZIMAGE_MAGIC 0x016f2818	/* arch/arm/boot/compressed/head.S, word at offset 0x24 */
#define IND_DESTINATION 0x1
#define IND_INDIRECTION 0x2
#define IND_DONE 0x4
#define IND_SOURCE 0x8

static char *kernel;
static char *initrd;
static char *dtb;
static char *cmdline;
static char *append;
static char *prepare = "devices";
static bool probe;
static ulong initrd_at;
static ulong dtb_at;
module_param(kernel, charp, 0444);
MODULE_PARM_DESC(kernel, "the new kernel (arm Image or zImage)");
module_param(initrd, charp, 0444);
MODULE_PARM_DESC(initrd, "the new ramdisk (none: the device tree loses linux,initrd-*)");
module_param(dtb, charp, 0444);
MODULE_PARM_DESC(dtb, "a device tree file instead of the live one");
module_param(cmdline, charp, 0444);
MODULE_PARM_DESC(cmdline, "bootargs of the new kernel instead of the current ones");
module_param(append, charp, 0444);
MODULE_PARM_DESC(append, "words added to the bootargs");
module_param(prepare, charp, 0444);
MODULE_PARM_DESC(prepare, "devices (default: device shutdown), keepmmc (device shutdown, the eMMC left powered), "
		 "restart (+ reboot notifiers, as kernel_kexec), none");
module_param(probe, bool, 0444);
MODULE_PARM_DESC(probe, "print what a start would use and stay out");
module_param(initrd_at, ulong, 0444);
module_param(dtb_at, ulong, 0444);
static ulong ram = LK_RAM_PHYS;
static bool ramlog;
static char *ramread;
module_param(ram, ulong, 0444);
MODULE_PARM_DESC(ram, "physical address of the 4 MiB RAM log area (0: none)");
module_param(ramlog, bool, 0444);
MODULE_PARM_DESC(ramlog, "in the new kernel: keep its log in the RAM log area");
module_param(ramread, charp, 0444);
MODULE_PARM_DESC(ramread, "write the RAM log area to this file and stay out");
static uint wdt = 60;
static uint wdt_feed = 60;
module_param(wdt, uint, 0444);
MODULE_PARM_DESC(wdt, "old kernel: watchdog limit in seconds set at the start when it is on (20..60, 0: untouched)");
module_param(wdt_feed, uint, 0444);
MODULE_PARM_DESC(wdt_feed, "new kernel (ramlog=1): feed the watchdog (limit 20 s) for this many seconds (0..120)");
static bool upll_on;
module_param(upll_on, bool, 0444);
MODULE_PARM_DESC(upll_on, "start: after the device walk, the USB UPLL on again as the vendor ehci resume does "
		 "(PM byte 0x1f022200 bit 1 cleared + 800 us, only when set)");

#define LK_UPLL_PHYS 0x1f022200UL	/* PM byte, bit 1 = USB UPLL off (vendor ehci-hcd.ko, virt fd022200) */
#define LK_UPLL_OFF 0x02

static bool utmi_on;
module_param(utmi_on, bool, 0444);
MODULE_PARM_DESC(utmi_on, "start: after the device walk, the UTMI of Mstar-ehci-3/-4 powered up again as the vendor "
		 "ehci resume does (only when its shutdown mark UTMI[0] bit 2 is set)");

#define LK_UTMI_N 2
static const unsigned long lk_utmi_phys[LK_UTMI_N] = {
	0x1f022900UL,	/* Mstar-ehci-3 UTMI (vendor ehci-hcd.ko probe 0xc5c8: virt fd022900) */
	0x1f023500UL,	/* Mstar-ehci-4 UTMI (probe 0xc5e0: virt fd023500) */
};
static const unsigned int lk_utmi_port[LK_UTMI_N] = { 3, 4 };
#define LK_UTMI_LEN 0x40
#define LK_UTMI_PDN 0x04	/* UTMI[0] bit 2: set by the shutdown/suspend of a flag port, cleared only by resume */

static bool mma_keep;
module_param(mma_keep, bool, 0444);
MODULE_PARM_DESC(mma_keep, "the pages of the video buffers that OP-TEE still has are reserved in the new kernel; end the processes "
		 "that have some before the load");

static bool optee_off;
module_param(optee_off, bool, 0444);
MODULE_PARM_DESC(optee_off, "start: OP-TEE's shared-memory cache returned first (stock optee_disable_shm_cache, before "
		 "the CPU offline and the device walk); the load is refused when the OP-TEE driver is not bound");

#define LK_WDT_PHYS 0x1f006000UL	/* RIU bank 0x3000 of the PM block (IO_PHYS 0x1f000000 = IO_VIRT 0xfd000000) */
#define LK_WDT_CLR 0x00			/* byte, 1: the count starts again (HAL_WDT_Clear) */
#define LK_WDT_RST 0x08			/* bit 0: the last reset came from the watchdog (HAL_WDT_IsReset) */
#define LK_WDT_MAX_L 0x10		/* limit, low 16 bits (HAL_WDT_SetTimer) */
#define LK_WDT_MAX_H 0x14		/* limit, high 16 bits; limit 0 = off (HAL_WDT_Stop) */
#define LK_WDT_HZ 12000000U		/* MST_XTAL_CLOCK_HZ */

extern unsigned int __machine_arch_type;
extern const char lk_reloc[], lk_reloc_end[];
extern unsigned long lk_reloc_list, lk_reloc_start, lk_reloc_mach, lk_reloc_dtb;
#define LK_WORD(base, sym) ((unsigned long *)((char *)(base) + ((const char *)&(sym) - lk_reloc)))

/* kernel functions and data outside the export table, found by name (KALLSYMS_ALL) */
static struct {
	void (*soft_restart)(unsigned long addr);
	void (*restart_prepare)(char *cmd);
	void (*device_shutdown)(void);
	void **initial_boot_params;
	char **saved_command_line;
	unsigned long text, end;
	/* optional: facts, and kernel_restart_prepare's user mode helper step for prepare=devices */
	int *is_psci, *tee_type;
	unsigned long *smp_ops;
	struct blocking_notifier_head *reboot_list;
	int (*umh_disable)(int depth);	/* __usermodehelper_disable: usermodehelper_disable() is its inline */
	int *boot_cpu_mode;
	/* optional, RAM log */
	bool *always_kmsg_dump;
	void (**power_off_prepare)(void);
	void *pm_reboot_notify;
	/* optional, needed by prepare=keepmmc (v5) */
	struct kset **devices_kset;
	void (*block_probing)(void);		/* device_block_probing */
	void (*cpufreq_suspend)(void);
	struct bus_type *mmc_bus;		/* mmc_bus_type */
	void (*mmc_blk_shutdown)(struct mmc_card *card);
	/* optional, needed by optee_off=1 (v8); at the end so the offsets above stay those of v7 */
	void (*optee_disable)(void *optee);	/* optee_disable_shm_cache(struct optee *) */
	void (*optee_enable)(void *optee);	/* optee_enable_shm_cache(struct optee *) */
	void **optee_svc;			/* static struct optee *optee_svc of the 4.19 driver */
	void *optee_smc, *optee_hvc;		/* optee_smccc_smc / optee_smccc_hvc: the two invoke_fn of the driver */
	void *mma_dev;				/* the static state of the vendor's memory manager, needed by mma_keep=1 (v9) */
} ks;

struct lk_seg {
	const char *what;
	phys_addr_t dest;
	size_t len;
};

static struct {
	bool ready;
	struct list_head pages;		/* every page this image owns (page->lru) */
	struct page *control;
	unsigned long *entry, *last;	/* next free slot / link slot of the current list page */
	phys_addr_t head;
	struct lk_seg seg[3];
	int nseg;
	phys_addr_t entry_pa, dtb_pa;
} im;

static int lk_symbols(void)
{
	int miss = 0;
#define LK_SYM(field, name) do { \
		*(unsigned long *)&ks.field = kallsyms_lookup_name(name); \
		pr_info(LK "%-24s %08lx\n", name, *(unsigned long *)&ks.field); \
		if (!*(unsigned long *)&ks.field) miss++; \
	} while (0)
	LK_SYM(soft_restart, "soft_restart");
	LK_SYM(restart_prepare, "kernel_restart_prepare");
	LK_SYM(device_shutdown, "device_shutdown");
	LK_SYM(initial_boot_params, "initial_boot_params");
	LK_SYM(saved_command_line, "saved_command_line");
	LK_SYM(text, "_text");
	LK_SYM(end, "_end");
#define LK_OPT(field, name) do { \
		*(unsigned long *)&ks.field = kallsyms_lookup_name(name); \
		pr_info(LK "%-24s %08lx (optional)\n", name, *(unsigned long *)&ks.field); \
	} while (0)
	LK_OPT(is_psci, "isPSCI");
	LK_OPT(tee_type, "TEEINFO_TYPTE");
	LK_OPT(smp_ops, "smp_ops");
	LK_OPT(reboot_list, "reboot_notifier_list");
	LK_OPT(umh_disable, "__usermodehelper_disable");
	LK_OPT(boot_cpu_mode, "__boot_cpu_mode");
	LK_OPT(always_kmsg_dump, "always_kmsg_dump");
	LK_OPT(power_off_prepare, "pm_power_off_prepare");
	LK_OPT(pm_reboot_notify, "MDrv_PM_Reboot_Notify");
	LK_OPT(devices_kset, "devices_kset");
	LK_OPT(block_probing, "device_block_probing");
	LK_OPT(cpufreq_suspend, "cpufreq_suspend");
	LK_OPT(mmc_bus, "mmc_bus_type");
	LK_OPT(mmc_blk_shutdown, "mmc_blk_shutdown");
	LK_OPT(optee_disable, "optee_disable_shm_cache");
	LK_OPT(optee_enable, "optee_enable_shm_cache");
	LK_OPT(optee_svc, "optee_svc");
	LK_OPT(optee_smc, "optee_smccc_smc");
	LK_OPT(optee_hvc, "optee_smccc_hvc");
	LK_OPT(mma_dev, "mma_dev");
#undef LK_OPT
#undef LK_SYM
	if (miss)
		pr_err(LK "%d kernel symbols not found\n", miss);
	return miss ? -ENOENT : 0;
}

static bool lk_in_dest(phys_addr_t pa, size_t len)
{
	int i;

	for (i = 0; i < im.nseg; i++)
		if (pa < im.seg[i].dest + PAGE_ALIGN(im.seg[i].len) && im.seg[i].dest < pa + len)
			return true;
	return false;
}

/* a lowmem page outside every destination, owned by the image */
static struct page *lk_alloc(void)
{
	LIST_HEAD(skipped);
	struct page *p, *t, *n;

	for (;;) {
		p = alloc_page(GFP_KERNEL | __GFP_NOWARN);
		if (!p || !lk_in_dest(page_to_phys(p), PAGE_SIZE))
			break;
		list_add(&p->lru, &skipped);	/* kept until the loop ends, so the allocator does not return it again */
	}
	list_for_each_entry_safe(t, n, &skipped, lru) {
		list_del(&t->lru);
		__free_page(t);
	}
	if (p)
		list_add(&p->lru, &im.pages);
	return p;
}

static void lk_free(void)
{
	struct page *p, *t;

	list_for_each_entry_safe(p, t, &im.pages, lru) {
		list_del(&p->lru);
		__free_page(p);
	}
	im.ready = false;
	im.control = NULL;
	im.entry = im.last = NULL;
}

static int lk_add(unsigned long e)
{
	if (im.entry == im.last) {	/* one slot left: it links the next list page */
		struct page *n = lk_alloc();

		if (!n)
			return -ENOMEM;
		*im.entry = page_to_phys(n) | IND_INDIRECTION;
		im.entry = page_address(n);
		im.last = im.entry + PAGE_SIZE / sizeof(unsigned long) - 1;
	}
	*im.entry++ = e;
	return 0;
}

static int lk_copy(const struct lk_seg *s, const void *buf)
{
	size_t off;
	int ret = lk_add(s->dest | IND_DESTINATION);

	for (off = 0; !ret && off < s->len; off += PAGE_SIZE) {
		struct page *p = lk_alloc();
		size_t n = min_t(size_t, s->len - off, PAGE_SIZE);
		void *a;

		if (!p)
			return -ENOMEM;
		a = page_address(p);
		memcpy(a, buf + off, n);
		if (n < PAGE_SIZE)
			memset(a + n, 0, PAGE_SIZE - n);
		ret = lk_add(page_to_phys(p) | IND_SOURCE);
	}
	return ret;
}

static int lk_read(const char *path, void **buf, size_t *len, enum kernel_read_file_id id)
{
	loff_t size = 0;
	int ret;

	*buf = NULL;
	ret = kernel_read_file_from_path(path, buf, &size, LK_MAX_FILE, id);
	if (ret) {
		pr_err(LK "%s: read failed (%d)\n", path, ret);
		return ret;
	}
	*len = size;
	pr_info(LK "%s: %zu bytes\n", path, *len);
	return 0;
}

/* every page of a destination is RAM the running kernel maps (lowmem) */
static int lk_check_ram(const struct lk_seg *s)
{
	unsigned long pfn;

	for (pfn = PHYS_PFN(s->dest); pfn < PHYS_PFN(s->dest + PAGE_ALIGN(s->len)); pfn++)
		if (!pfn_valid(pfn) || PageHighMem(pfn_to_page(pfn))) {
			pr_err(LK "%s at %pa: page %lx is not lowmem RAM\n", s->what, &s->dest, pfn);
			return -ERANGE;
		}
	return 0;
}

static const void *lk_live_fdt(void)
{
	const void *f = ks.initial_boot_params ? *ks.initial_boot_params : NULL;

	return f && fdt_check_header(f) == 0 ? f : NULL;
}

static void lk_show_fdt(const char *what, const void *f)
{
	int off, len, n = 0;
	const char *s;
	const fdt32_t *v;

	if (!f) {
		pr_info(LK "%s device tree: none\n", what);
		return;
	}
	pr_info(LK "%s device tree: %u bytes, version %u\n", what, fdt_totalsize(f), fdt_version(f));
	off = fdt_path_offset(f, "/chosen");
	s = off >= 0 ? fdt_getprop(f, off, "bootargs", &len) : NULL;
	pr_info(LK "  /chosen bootargs: %s\n", s ? s : "(none)");
	v = off >= 0 ? fdt_getprop(f, off, "linux,initrd-start", &len) : NULL;
	if (v)
		pr_info(LK "  /chosen linux,initrd-start: %08x (%d bytes)\n", fdt32_to_cpu(v[len / 4 - 1]), len);
	v = off >= 0 ? fdt_getprop(f, off, "linux,initrd-end", &len) : NULL;
	if (v)
		pr_info(LK "  /chosen linux,initrd-end: %08x\n", fdt32_to_cpu(v[len / 4 - 1]));
	for (off = fdt_next_node(f, -1, NULL); off >= 0; off = fdt_next_node(f, off, NULL)) {
		s = fdt_getprop(f, off, "device_type", &len);
		if (s && !strcmp(s, "memory")) {
			v = fdt_getprop(f, off, "reg", &len);
			pr_info(LK "  memory node %s: %d bytes of reg, first %08x %08x\n", fdt_get_name(f, off, NULL),
				v ? len : 0, v && len >= 8 ? fdt32_to_cpu(v[0]) : 0, v && len >= 8 ? fdt32_to_cpu(v[1]) : 0);
			n++;
		}
	}
	pr_info(LK "  memory nodes: %d, reserved-memory: %s, psci: %s, memreserve entries: %d\n", n,
		fdt_path_offset(f, "/reserved-memory") >= 0 ? "yes" : "no",
		fdt_path_offset(f, "/psci") >= 0 ? "yes" : "no", fdt_num_mem_rsv(f));
	{
		int nodes = 0, props = 0, depth = 0, p;

		for (off = 0; off >= 0; off = fdt_next_node(f, off, &depth)) {
			nodes++;
			fdt_for_each_property_offset(p, f, off)
				props++;
		}
		pr_info(LK "  nodes %d, properties %d, struct %u + strings %u bytes\n", nodes, props,
			fdt_size_dt_struct(f), fdt_size_dt_strings(f));
	}
}

/* ---- the video buffers that OP-TEE keeps (v9, mma_keep=1) ---- */

/* the early memory lists of the new kernel hold 128 regions, and it has a few of its own */
#define LK_MMA_RUNS 96
/* struct mma_dev and its buffer handle, as the stock code of 1.7.116, 1.8.127 and G0080 1.1.10 uses them */
#define LK_MMA_LIST 0x3c	/* mma_dev: the list of the buffers, with its mutex at 0x28 (__mma_find_buf_handle) */
#define LK_MMA_LOCK 0x28
#define LK_MMA_NODE 0x44	/* handle: its node in that list; its tag, 16 bytes, is at 0 */
#define LK_MMA_SGT 0x58		/* handle: struct sg_table * of its pages (__mma_alloc_internal) */
#define LK_MMA_MAPPED 0x70	/* handle: mapped in OP-TEE (__mma_handle_release) */

static struct { phys_addr_t pa; size_t len; } mma_run[LK_MMA_RUNS];
static unsigned int mma_runs;

/* the runs of pages of every buffer that is still mapped; reads only */
static int lk_mma_find(void)
{
	struct list_head *head, *p;
	struct mutex *lock;
	size_t all = 0;
	int n = 0, ret = 0;

	mma_runs = 0;
	if (!ks.mma_dev) {
		pr_err(LK "mma: no mma_dev in this kernel: refused\n");
		return -ENOENT;
	}
	head = ks.mma_dev + LK_MMA_LIST;
	lock = ks.mma_dev + LK_MMA_LOCK;
	mutex_lock(lock);
	list_for_each(p, head) {
		char *h = (char *)p - LK_MMA_NODE;
		struct sg_table *t = *(struct sg_table **)(h + LK_MMA_SGT);
		struct scatterlist *sg;
		size_t len = 0;
		int i;

		if (!*(u8 *)(h + LK_MMA_MAPPED))
			continue;
		if (!virt_addr_valid(t) || !t->nents) {
			pr_err(LK "mma: %.16s has no pages to read: refused\n", h);
			ret = -EINVAL;
			break;
		}
		for_each_sg(t->sgl, sg, t->nents, i) {
			phys_addr_t pa = page_to_phys(sg_page(sg));

			len += sg->length;
			if (mma_runs && mma_run[mma_runs - 1].pa + mma_run[mma_runs - 1].len == pa) {
				mma_run[mma_runs - 1].len += sg->length;
				continue;
			}
			if (mma_runs == LK_MMA_RUNS) {
				ret = -E2BIG;
				break;
			}
			mma_run[mma_runs].pa = pa;
			mma_run[mma_runs++].len = sg->length;
		}
		pr_info(LK "mma: %.16s still has %zu KiB\n", h, len >> 10);
		all += len;
		n++;
		if (ret)
			break;
	}
	mutex_unlock(lock);
	if (ret == -E2BIG)
		pr_err(LK "mma: more than %d pieces, end the processes with video buffers first: refused\n", LK_MMA_RUNS);
	else if (!ret)
		pr_info(LK "mma: %d buffers, %zu KiB in %u pieces stay out of the new kernel\n", n, all >> 10, mma_runs);
	return ret;
}

static int lk_mma_reserve(void *f)
{
	unsigned int i;
	int ret = 0;

	for (i = 0; i < mma_runs && !ret; i++)
		ret = fdt_add_mem_rsv(f, mma_run[i].pa, mma_run[i].len);
	return ret;
}

/* the device tree of the new kernel: src with /chosen initrd and bootargs set, in a kmalloc'ed buffer */
static void *lk_make_fdt(const void *src, phys_addr_t ia, size_t ilen, size_t *len)
{
	const char *cur = NULL;
	char *args = NULL;
	void *f = NULL;
	int off, plen, size, ret;

	size = fdt_totalsize(src) + 8192 + mma_runs * sizeof(struct fdt_reserve_entry) + (cmdline ? strlen(cmdline) : 0) + (append ? strlen(append) : 0)
		+ (ks.saved_command_line && *ks.saved_command_line ? strlen(*ks.saved_command_line) : 0);
	f = kzalloc(size, GFP_KERNEL);
	if (!f)
		return NULL;
	ret = fdt_open_into(src, f, size);
	off = ret ? ret : fdt_path_offset(f, "/chosen");
	if (off == -FDT_ERR_NOTFOUND)
		off = fdt_add_subnode(f, 0, "chosen");
	if (off < 0)
		goto bad;
	if (cmdline)
		cur = cmdline;
	else
		cur = fdt_getprop(f, off, "bootargs", &plen);
	if (!cur && ks.saved_command_line)
		cur = *ks.saved_command_line;
	args = kasprintf(GFP_KERNEL, "%s%s%s", cur ? cur : "", append && *append ? " " : "", append ? append : "");
	if (!args)
		goto bad;
	ret = fdt_setprop_string(f, off, "bootargs", args);
	if (!ret && ilen) {
		ret = fdt_setprop_u32(f, off, "linux,initrd-start", (u32)ia);
		if (!ret)
			ret = fdt_setprop_u32(f, off, "linux,initrd-end", (u32)(ia + ilen));
	} else if (!ret) {
		fdt_delprop(f, off, "linux,initrd-start");
		fdt_delprop(f, off, "linux,initrd-end");
	}
	if (!ret)
		ret = lk_mma_reserve(f);
	if (!ret)
		ret = fdt_pack(f);
	if (ret) {
		off = ret;
		goto bad;
	}
	kfree(args);
	*len = fdt_totalsize(f);
	return f;
bad:
	pr_err(LK "device tree: %s\n", fdt_strerror(off));
	kfree(args);
	kfree(f);
	return NULL;
}

static void lk_show_cpus(void)
{
	int cpu;

	pr_info(LK "cpus online %u possible %u\n", num_online_cpus(), num_possible_cpus());
	for_each_possible_cpu(cpu)
		pr_info(LK "  cpu%d online %d hotpluggable %d\n", cpu, cpu_online(cpu), cpu_is_hotpluggable(cpu));
}

static void lk_facts(void)
{
	struct notifier_block *nb;
	int i;

	pr_info(LK "machine number %08x (r1 of the new kernel), boot cpu mode %08x\n", __machine_arch_type,
		ks.boot_cpu_mode ? *ks.boot_cpu_mode : -1);
	pr_info(LK "isPSCI %d, TEEINFO_TYPTE %d (stock parks an offline CPU by PSCI when 0 and 2, else by the TEE "
		"core-off call when TEE is 2, then a WFI loop on pen_release)\n",
		ks.is_psci ? *ks.is_psci : -99, ks.tee_type ? *ks.tee_type : -99);
	if (ks.smp_ops)
		for (i = 0; i < 8; i++)
			pr_info(LK "  smp_ops[%d] %ps\n", i, (void *)ks.smp_ops[i]);
	if (ks.reboot_list) {
		down_read(&ks.reboot_list->rwsem);
		for (nb = ks.reboot_list->head; nb; nb = nb->next)
			pr_info(LK "  reboot notifier %ps (priority %d)\n", nb->notifier_call, nb->priority);
		up_read(&ks.reboot_list->rwsem);
	}
}

/* ---- the hardware watchdog (v4) ---- */

static void __iomem *wdt_base;

static int lk_wdt_map(void)
{
	if (wdt_base)
		return 0;
	if (pfn_valid(PHYS_PFN(LK_WDT_PHYS))) {
		pr_err(LK "watchdog %#lx is System RAM?! not touched\n", LK_WDT_PHYS);
		return -EINVAL;
	}
	wdt_base = ioremap(LK_WDT_PHYS, 0x20);
	if (!wdt_base)
		pr_err(LK "watchdog %#lx: ioremap failed\n", LK_WDT_PHYS);
	return wdt_base ? 0 : -ENOMEM;
}

static u32 lk_wdt_limit(void)
{
	return readw(wdt_base + LK_WDT_MAX_L) | (u32)readw(wdt_base + LK_WDT_MAX_H) << 16;
}

static void lk_wdt_kick(void)
{
	writeb(1, wdt_base + LK_WDT_CLR);
	wmb();
}

/* count restarted first, so no limit written on the way is below the count; nothing printed (may run after prepare) */
static void lk_wdt_set(u32 sec)
{
	u32 t = sec * LK_WDT_HZ;

	lk_wdt_kick();
	writew(t & 0xffff, wdt_base + LK_WDT_MAX_L);
	wmb();
	writew(t >> 16, wdt_base + LK_WDT_MAX_H);
	wmb();
	lk_wdt_kick();
}

static void lk_wdt_show(const char *when)
{
	u32 t = lk_wdt_limit();

	pr_info(LK "wdt %s: limit %u ticks = %u.%03u s (%s), last reset by the watchdog %u\n", when, t, t / LK_WDT_HZ,
		(t % LK_WDT_HZ) / (LK_WDT_HZ / 1000), t ? "on" : "off", readb(wdt_base + LK_WDT_RST) & 1);
}

/* ---- the USB UPLL of the PM block (v6, upll_on=1) ---- */

static void __iomem *upll_base;
static u8 upll_before = 0xff, upll_after = 0xff;
static char upll_note[24];

/* load: map and read the byte (read only) */
static int lk_upll_map(void)
{
	u8 v;

	if (pfn_valid(PHYS_PFN(LK_UPLL_PHYS))) {
		pr_err(LK "upll %#lx is System RAM?! not touched\n", LK_UPLL_PHYS);
		return -EINVAL;
	}
	upll_base = ioremap(LK_UPLL_PHYS, 1);
	if (!upll_base) {
		pr_err(LK "upll %#lx: ioremap failed\n", LK_UPLL_PHYS);
		return -ENOMEM;
	}
	v = readb(upll_base);
	pr_info(LK "upll: PM byte %#lx = 0x%02x now, bit 1 (USB UPLL off) %u; at the start, after the device walk: bit 1 "
		"cleared + 800 us when set (vendor ehci resume)\n", LK_UPLL_PHYS, v, (v & LK_UPLL_OFF) >> 1);
	return 0;
}

/*
 * start, after the device walk: ehci_hcd_mstar_drv_resume_wrap of the vendor ehci-hcd.ko (560e749d, 0xcac4-0xcb08)
 * byte for byte: dsb st; ldrb; dsb sy; bic #2; strb; udelay(800); ldrb; dsb sy. The store only when bit 1 is set
 * (the last ehci shutdown set it). Nothing printed (runs after prepare).
 */
static noinline void lk_upll_on(void)
{
	u8 v;

	dsb(st);
	v = __raw_readb(upll_base);
	dsb(sy);
	upll_before = v;
	if (v & LK_UPLL_OFF) {
		__raw_writeb(v & ~LK_UPLL_OFF, upll_base);
		udelay(800);
	}
	upll_after = __raw_readb(upll_base);
	dsb(sy);
}

/* ---- the UTMI of the two flag ports of the vendor ehci (v7, utmi_on=1) ---- */

static void __iomem *utmi_base[LK_UTMI_N];
static u8 utmi_before[LK_UTMI_N][4], utmi_after[LK_UTMI_N][4];
static bool utmi_done[LK_UTMI_N];
static char jump_note[72];
static const unsigned int lk_utmi_off[4] = { 0x00, 0x01, 0x10, 0x20 };

static void lk_utmi_unmap(void)
{
	int i;

	for (i = 0; i < LK_UTMI_N; i++)
		if (utmi_base[i]) {
			iounmap(utmi_base[i]);
			utmi_base[i] = NULL;
		}
}

/* load: map and read bytes 0x00, 0x01, 0x10, 0x20 of each UTMI (read only) */
static int lk_utmi_map(void)
{
	int i;

	for (i = 0; i < LK_UTMI_N; i++) {
		u8 b[4];
		int k;

		if (pfn_valid(PHYS_PFN(lk_utmi_phys[i]))) {
			pr_err(LK "utmi %#lx is System RAM?! not touched\n", lk_utmi_phys[i]);
			lk_utmi_unmap();
			return -EINVAL;
		}
		utmi_base[i] = ioremap(lk_utmi_phys[i], LK_UTMI_LEN);
		if (!utmi_base[i]) {
			pr_err(LK "utmi %#lx: ioremap failed\n", lk_utmi_phys[i]);
			lk_utmi_unmap();
			return -ENOMEM;
		}
		for (k = 0; k < 4; k++)
			b[k] = readb(utmi_base[i] + lk_utmi_off[k]);
		pr_info(LK "utmi: port %u UTMI %#lx: [00]=0x%02x [01]=0x%02x [10]=0x%02x [20]=0x%02x; powered down "
			"(shutdown mark [00] bit 2) %u; at the start, after the device walk: the vendor ehci resume block when "
			"the mark is set\n", lk_utmi_port[i], lk_utmi_phys[i], b[0], b[1], b[2], b[3],
			(b[0] & LK_UTMI_PDN) >> 2);
	}
	return 0;
}

/*
 * start, after the device walk and the UPLL step: for each flag port the block of ehci_hcd_mstar_drv_resume_wrap of
 * the vendor ehci-hcd.ko (560e749d, 0xcb38-0xcbd4) byte for byte, only when UTMI[0] bit 2 (set by the vendor shutdown)
 * is set: [0x20] |= 0x40; [0x01] &= 0x80; [0x00] &= ~0x04; [0x10] |= 0x02; each as dsb st, ldrb, dsb sy, modify,
 * strb; then udelay(10). Nothing printed (runs after prepare).
 */
static noinline void lk_utmi_rmw(void __iomem *r, u8 set, u8 keep)
{
	u8 v;

	dsb(st);
	v = __raw_readb(r);
	dsb(sy);
	__raw_writeb((v & keep) | set, r);
}

static noinline void lk_utmi_on(void)
{
	int i, k;

	for (i = 0; i < LK_UTMI_N; i++) {
		void __iomem *b = utmi_base[i];

		if (!b)
			continue;
		dsb(st);
		for (k = 0; k < 4; k++)
			utmi_before[i][k] = __raw_readb(b + lk_utmi_off[k]);
		dsb(sy);
		if (utmi_before[i][0] & LK_UTMI_PDN) {
			lk_utmi_rmw(b + 0x20, 0x40, 0xff);
			lk_utmi_rmw(b + 0x01, 0x00, 0x80);
			lk_utmi_rmw(b + 0x00, 0x00, 0xfb);
			lk_utmi_rmw(b + 0x10, 0x02, 0xff);
			udelay(10);
			utmi_done[i] = true;
		}
		for (k = 0; k < 4; k++)
			utmi_after[i][k] = __raw_readb(b + lk_utmi_off[k]);
		dsb(sy);
	}
}

/* ---- OP-TEE's shared-memory cache (v8, optee_off=1) ---- */

static struct {
	void *optee;	/* struct optee * of the stock driver (optee_svc), set by lk_tee_check */
	bool off;	/* our optee_disable_shm_cache returned: the cache goes back on at any refusal */
	u32 ms;
} lt;

/* the stock OP-TEE driver bound and every name found: 0; else the reason is printed and the caller refuses */
static int lk_tee_check(const char *when)
{
	void *o, *fn;

	if (!ks.optee_disable || !ks.optee_enable || !ks.optee_svc || !ks.optee_smc || !ks.optee_hvc) {
		pr_err(LK "optee %s: kernel symbols missing (optee_disable_shm_cache %d, optee_enable_shm_cache %d, optee_svc "
		       "%d, optee_smccc_smc %d, optee_smccc_hvc %d): refused\n", when, !!ks.optee_disable, !!ks.optee_enable,
		       !!ks.optee_svc, !!ks.optee_smc, !!ks.optee_hvc);
		return -ENOENT;
	}
	o = READ_ONCE(*ks.optee_svc);
	if (!o) {
		pr_err(LK "optee %s: optee_svc is NULL, the OP-TEE driver is not bound: refused\n", when);
		return -ENODEV;
	}
	/* struct optee of 4.19: supp_teedev, teedev, invoke_fn (the stock optee_disable_shm_cache calls [optee + 8]) */
	fn = READ_ONCE(((void **)o)[2]);
	if (fn != ks.optee_smc && fn != ks.optee_hvc) {
		pr_err(LK "optee %s: optee_svc %px has invoke_fn %px, not optee_smccc_smc %px or _hvc %px: refused\n", when,
		       o, fn, ks.optee_smc, ks.optee_hvc);
		return -ENODEV;
	}
	lt.optee = o;
	pr_info(LK "optee %s: driver bound (optee_svc %px, invoke_fn %s); before the CPU offline: optee_disable_shm_cache "
		"%px (enable %px when refused)\n", when, o, fn == ks.optee_smc ? "optee_smccc_smc" : "optee_smccc_hvc",
		ks.optee_disable, ks.optee_enable);
	return 0;
}

/*
 * the first step of the start (lk_offline) or tee_off=1: the stock optee_disable_shm_cache(optee_svc), as the
 * upstream .shutdown does (f25889f93184), while tee-supplicant and the clients still run. It returns nothing: it
 * loops until OP-TEE has no cached cookie left (each one freed by tee_shm_free) and waits on busy secure threads.
 */
static int lk_tee_off(void)
{
	unsigned long t0;
	int ret;

	if (!optee_off || lt.off)
		return 0;
	ret = lk_tee_check("start");
	if (ret)
		return ret;
	t0 = jiffies;
	ks.optee_disable(lt.optee);
	lt.ms = jiffies_to_msecs(jiffies - t0);
	lt.off = true;
	pr_info(LK "optee: optee_disable_shm_cache(%px) returned after %u ms: OP-TEE holds no cached shared memory of this "
		"kernel (enabled again if the start is refused)\n", lt.optee, lt.ms);
	return 0;
}

/* any refusal after lk_tee_off: the stock system gets its cache back */
static void lk_tee_on(void)
{
	if (!lt.off)
		return;
	ks.optee_enable(lt.optee);
	lt.off = false;
	pr_info(LK "optee: optee_enable_shm_cache(%px) returned: the stock cache is on again\n", lt.optee);
}

static int lk_tee_set(const char *val, const struct kernel_param *kp)
{
	bool on;
	int ret = kstrtobool(val, &on);

	if (ret)
		return ret;
	if (!on) {
		lk_tee_on();
		return 0;
	}
	if (!optee_off)
		return -EINVAL;
	return im.ready ? lk_tee_off() : -ENOEXEC;
}

static const struct kernel_param_ops lk_tee_ops = {
	.set = lk_tee_set,
	.get = param_get_bool,
};
static bool tee_off;
module_param_cb(tee_off, &lk_tee_ops, &tee_off, 0200);
MODULE_PARM_DESC(tee_off, "write 1 (optee_off=1, after the load): optee_disable_shm_cache now; 0: enable it again");

/* ---- prepare=keepmmc: device_shutdown() with the eMMC left alive (v5) ---- */

/* struct mmc_driver of this kernel (drivers/mmc/core/bus.h, not a public header) */
struct lk_mmc_driver {
	struct device_driver drv;
	int (*probe)(struct mmc_card *card);
	void (*remove)(struct mmc_card *card);
	void (*shutdown)(struct mmc_card *card);
};

/* the offsets the stock kernel's own code uses (kernel_110: device_shutdown c065c688, mmc_bus_shutdown c084ecd0,
 * mmc_blk_shutdown c085de0c): a header that differs from the running kernel fails the build here */
/* a negative array size stops the compiler (BUILD_BUG_ON of 4.19 only leaves an unresolved symbol under clang) */
#define LK_OFF(type, member, want) ((void)sizeof(char[1 - 2 * (offsetof(type, member) != (want))]))

static void __init lk_layout_check(void)
{
	LK_OFF(struct device, parent, 0);
	LK_OFF(struct device, kobj.entry, 12);
	LK_OFF(struct device, mutex, 52);
	LK_OFF(struct device, bus, 72);
	LK_OFF(struct device, driver, 76);
	LK_OFF(struct device, driver_data, 84);
	LK_OFF(struct device, power.usage_count, 232);
	LK_OFF(struct device, class, 396);
	LK_OFF(struct class, shutdown_pre, 36);
	LK_OFF(struct bus_type, shutdown, 44);
	LK_OFF(struct device_driver, shutdown, 44);
	LK_OFF(struct kset, list, 0);
	LK_OFF(struct kset, list_lock, 8);
	LK_OFF(struct mmc_card, host, 0);
	LK_OFF(struct mmc_card, dev, 8);
	LK_OFF(struct lk_mmc_driver, shutdown, 80);
	LK_OFF(struct mmc_host, bus_ops, 696);
}

static struct {
	u32 devices;	/* devices the walk took off the list */
	u32 called;	/* bus or driver shutdown called */
	u32 mmc_kept;	/* mmc bus devices: driver shutdown only */
} kw;

static bool lk_on_mmc_bus(struct device *dev)
{
	return ks.mmc_bus && dev->bus == ks.mmc_bus;
}

/* mmc_bus_shutdown() without its second half: the block driver's shutdown (the queues stop once the requests in
 * flight end), not host->bus_ops->shutdown (power-off notification or sleep, power off, clock gating) */
static void lk_mmc_keep(struct device *dev)
{
	struct mmc_card *card = container_of(dev, struct mmc_card, dev);
	struct lk_mmc_driver *drv = dev->driver ? container_of(dev->driver, struct lk_mmc_driver, drv) : NULL;

	if (drv && drv->shutdown)
		drv->shutdown(card);
	kw.mmc_kept++;
}

/* device_shutdown() of this kernel step by step (drivers/base/core.c of 4.19, kernel_110 c065c688), the devices on
 * the mmc bus excepted. Nothing printed: it runs after the point of no return and the console may go down on the way.
 * noinline: so it can be run alone in an emulator, next to the device_shutdown of the stock */
static noinline void lk_shutdown_keep_mmc(void)
{
	struct kset *kset = *ks.devices_kset;
	struct device *dev, *parent;

	wait_for_device_probe();
	ks.block_probing();
	ks.cpufreq_suspend();
	spin_lock(&kset->list_lock);
	while (!list_empty(&kset->list)) {
		dev = list_entry(kset->list.prev, struct device, kobj.entry);
		parent = get_device(dev->parent);
		get_device(dev);
		list_del_init(&dev->kobj.entry);
		spin_unlock(&kset->list_lock);
		if (parent)
			device_lock(parent);
		device_lock(dev);
		pm_runtime_get_noresume(dev);
		pm_runtime_barrier(dev);
		kw.devices++;
		if (dev->class && dev->class->shutdown_pre)
			dev->class->shutdown_pre(dev);
		if (lk_on_mmc_bus(dev)) {
			lk_mmc_keep(dev);
		} else if (dev->bus && dev->bus->shutdown) {
			dev->bus->shutdown(dev);
			kw.called++;
		} else if (dev->driver && dev->driver->shutdown) {
			dev->driver->shutdown(dev);
			kw.called++;
		}
		device_unlock(dev);
		if (parent)
			device_unlock(parent);
		put_device(dev);
		put_device(parent);
		spin_lock(&kset->list_lock);
	}
	spin_unlock(&kset->list_lock);
}

struct lk_keep_seen {
	int cards, bad;
};

static int lk_keep_one(struct device *dev, void *data)
{
	struct lk_keep_seen *s = data;
	struct mmc_card *card = container_of(dev, struct mmc_card, dev);
	struct lk_mmc_driver *drv = dev->driver ? container_of(dev->driver, struct lk_mmc_driver, drv) : NULL;
	struct mmc_host *host = card->host;
	void * const *ops = host ? (void * const *)host->bus_ops : NULL;
	bool ok = drv && drv->shutdown == ks.mmc_blk_shutdown;

	s->cards++;
	if (!ok)
		s->bad++;
	/* ops[8]: bus_ops->shutdown, at +32 in the stock mmc_bus_shutdown */
	pr_info(LK "keepmmc: card %s (host %s on %s): driver %s, shutdown %ps%s; skipped at the start: %ps %ps\n",
		dev_name(dev), host ? mmc_hostname(host) : "?", host && host->parent ? dev_name(host->parent) : "?",
		dev->driver ? dev->driver->name : "(none)", drv ? drv->shutdown : NULL,
		ok ? "" : " (NOT mmc_blk_shutdown)", ops, ops ? ops[8] : NULL);
	return 0;
}

/* every card on the mmc bus, and whether a keepmmc start can use them: 0 = yes */
static int lk_keep_report(void)
{
	struct lk_keep_seen s = { 0, 0 };

	if (!ks.devices_kset || !*ks.devices_kset || !ks.block_probing || !ks.cpufreq_suspend || !ks.mmc_bus ||
	    !ks.mmc_blk_shutdown) {
		pr_err(LK "keepmmc: kernel symbols missing (devices_kset %d, device_block_probing %d, cpufreq_suspend %d, "
		       "mmc_bus_type %d, mmc_blk_shutdown %d): refused\n", ks.devices_kset && *ks.devices_kset,
		       !!ks.block_probing, !!ks.cpufreq_suspend, !!ks.mmc_bus, !!ks.mmc_blk_shutdown);
		return -ENOENT;
	}
	bus_for_each_dev(ks.mmc_bus, NULL, &s, lk_keep_one);
	if (!s.cards || s.bad) {
		pr_err(LK "keepmmc: %d card(s), %d without mmc_blk_shutdown: refused\n", s.cards, s.bad);
		return -ENODEV;
	}
	pr_info(LK "keepmmc: ready, %d card(s): at the start their queues stop, the eMMC stays powered and clocked\n",
		s.cards);
	return 0;
}

/* ---- RAM log (lk_ram.h) ---- */

static uint32_t lk_crc(const void *p, size_t n)
{
	return crc32_le(~0U, p, n) ^ ~0U;
}

static struct {
	void __iomem *base;
	char *buf;		/* text of the old kernel's, periodic and probe records */
	char *fbuf;		/* text of the final records (kmsg dumper, power-off hook) */
	u32 tag, seq;
	int snaps;
	struct task_struct *thread;
	struct mutex lock;	/* buf between the thread and ramsnap */
	bool dumper_on, hooked, hook_fired;
	bool feeding;			/* v4: the thread restarts the watchdog count */
	void (*old_power_off)(void);
	void (*old_power_off_prepare)(void);
	struct notifier_block *pm_nb;	/* the MStar PM power-off notifier, set aside while hooked */
} rl;

static u32 lk_uptime_ms(void)
{
	return jiffies_to_msecs(jiffies - INITIAL_JIFFIES);
}

/* the kernel log as text into buf (newest records that fit); d: an active dumper (inside kmsg_dump) or NULL */
static size_t lk_log(char *buf, size_t cap, struct kmsg_dumper *d)
{
	struct kmsg_dumper own = { .active = true };	/* outside kmsg_dump() get_buffer wants an active dumper */
	size_t len = 0;

	if (!d) {
		d = &own;
		kmsg_dump_rewind(d);
	}
	kmsg_dump_get_buffer(d, false, buf, cap, &len);
	return len;
}

/* one record through the uncached mapping: header cleared, text, header; nothing printed (may run after prepare) */
static void lk_ram_put(int slot, u32 reason, const char *note, const char *text, size_t len)
{
	void __iomem *s = rl.base + slot * LK_RAM_SLOT;
	struct lk_ram_hdr h;

	if (len > LK_RAM_TEXT)
		len = LK_RAM_TEXT;
	memset_io(s, 0, LK_RAM_HDR);
	wmb();
	memcpy_toio(s + LK_RAM_HDR, text, len);
	lk_hdr_fill(&h, slot, ++rl.seq, reason, lk_uptime_ms(), text, len, rl.tag, note);
	wmb();
	memcpy_toio(s, &h, sizeof(h));
	mb();
}

static void lk_ram_log(int slot, u32 reason, const char *note)
{
	lk_ram_put(slot, reason, note, rl.buf, lk_log(rl.buf, LK_RAM_TEXT, NULL));
}

static int lk_ram_map(void)
{
	unsigned long pfn;

	if (!ram || (ram & ~PAGE_MASK)) {
		pr_err(LK "ram=%#lx: no RAM log area\n", ram);
		return -EINVAL;
	}
	for (pfn = PHYS_PFN(ram); pfn < PHYS_PFN(ram + LK_RAM_SIZE); pfn++)
		if (pfn_valid(pfn)) {
			pr_err(LK "ram log area %#lx: page %lx is System RAM, refused\n", ram, pfn);
			return -EINVAL;
		}
	rl.base = ioremap(ram, LK_RAM_SIZE);
	if (!rl.base) {
		pr_err(LK "ram log area %#lx: ioremap failed\n", ram);
		return -ENOMEM;
	}
	rl.buf = vmalloc(LK_RAM_TEXT);
	if (!rl.buf) {
		iounmap(rl.base);
		rl.base = NULL;
		return -ENOMEM;
	}
	rl.tag = (u32)jiffies ^ 0x4c4b5833U;
	pr_info(LK "ram log area %#lx .. +%#lx mapped (8 slots of %lu KiB)\n", ram, LK_RAM_SIZE, LK_RAM_SLOT >> 10);
	return 0;
}

/* old kernel, committed to the jump: clear the new kernel's slots, canary, log before prepare */
static void lk_ram_old_prepare(void)
{
	u32 i;
	int s;

	for (s = LK_SLOT_LOAD; s <= LK_SLOT_FINAL; s++)
		memset_io(rl.base + s * LK_RAM_SLOT, 0, LK_RAM_HDR);
	for (i = 0; i < LK_RAM_SLOT / 4; i++)
		writel_relaxed(lk_canary(i), rl.base + LK_SLOT_CANARY * LK_RAM_SLOT + i * 4);
	wmb();
	lk_ram_log(LK_SLOT_OLD, LK_R_PREPARE, "old: before prepare");
}

static void lk_dump(struct kmsg_dumper *d, enum kmsg_dump_reason reason)
{
	if (reason == KMSG_DUMP_EMERG && rl.hook_fired)
		return;		/* the power-off hook wrote the final record and restarts */
	lk_ram_put(LK_SLOT_FINAL, LK_R_KMSG + reason, "new: kmsg dump", rl.fbuf, lk_log(rl.fbuf, LK_RAM_TEXT, d));
}

static struct kmsg_dumper lk_dumper = { .dump = lk_dump };

static void lk_power_off(void)
{
	rl.hook_fired = true;
	lk_ram_put(LK_SLOT_FINAL, LK_R_POWEROFF_HOOK, "new: power off->restart", rl.fbuf,
		   lk_log(rl.fbuf, LK_RAM_TEXT, NULL));
	if (arm_pm_restart)
		arm_pm_restart(REBOOT_COLD, NULL);
	if (rl.old_power_off)
		rl.old_power_off();
}

static struct notifier_block *lk_find_notifier(void *fn)
{
	struct notifier_block *nb, *hit = NULL;

	if (!ks.reboot_list || !fn)
		return NULL;
	down_read(&ks.reboot_list->rwsem);
	for (nb = ks.reboot_list->head; nb; nb = nb->next)
		if ((void *)nb->notifier_call == fn)
			hit = nb;
	up_read(&ks.reboot_list->rwsem);
	return hit;
}

static void lk_hook(void)
{
	rl.old_power_off = pm_power_off;
	pm_power_off = lk_power_off;
	if (ks.power_off_prepare) {
		rl.old_power_off_prepare = *ks.power_off_prepare;
		*ks.power_off_prepare = NULL;
	}
	rl.pm_nb = lk_find_notifier(ks.pm_reboot_notify);
	if (rl.pm_nb && unregister_reboot_notifier(rl.pm_nb))
		rl.pm_nb = NULL;
	rl.hooked = true;
}

static void lk_unhook(void)
{
	if (!rl.hooked)
		return;
	if (pm_power_off == lk_power_off)
		pm_power_off = rl.old_power_off;
	if (ks.power_off_prepare && !*ks.power_off_prepare)
		*ks.power_off_prepare = rl.old_power_off_prepare;
	if (rl.pm_nb)
		register_reboot_notifier(rl.pm_nb);
	rl.pm_nb = NULL;
	rl.hooked = false;
}

static int lk_ram_thread(void *unused)
{
	unsigned long end = jiffies + 600 * HZ, feed_end = jiffies + wdt_feed * HZ;
	int n = 0;

	while (!kthread_should_stop() && time_before(jiffies, end)) {
		if (rl.feeding) {
			if (time_before(jiffies, feed_end)) {
				lk_wdt_kick();
			} else {
				rl.feeding = false;
				pr_info(LK "wdt: fed for %u s, now left to the stock gmpf (limit 20 s)\n", wdt_feed);
			}
		}
		if (rl.base) {
			mutex_lock(&rl.lock);
			lk_ram_log(n++ & 1 ? LK_SLOT_B : LK_SLOT_A, LK_R_PERIODIC, "new: periodic");
			mutex_unlock(&rl.lock);
		}
		msleep_interruptible(500);
	}
	lk_unhook();
	pr_info(LK "ram log: periodic snapshots and the power-off hook ended after %d snapshots\n", n);
	while (!kthread_should_stop())
		msleep_interruptible(1000);
	return 0;
}

/* the new kernel (ramlog=1): the watchdog fed for wdt_feed s; slot LOAD, dumper, hook, periodic thread; stays loaded */
static int lk_ram_start(void)
{
	int ret;

	if (wdt_feed > 120) {
		pr_err(LK "wdt_feed=%u: 0..120 seconds\n", wdt_feed);
		return -EINVAL;
	}
	if (wdt_feed && !lk_wdt_map()) {
		lk_wdt_show("new kernel, as the old one left it");
		if (lk_wdt_limit()) {
			lk_wdt_set(20);
			rl.feeding = true;
			lk_wdt_show("new kernel, set");
			pr_info(LK "wdt: fed every 0.5 s for %u s\n", wdt_feed);
		} else {
			pr_info(LK "wdt: off, left off\n");
		}
	}
	ret = lk_ram_map();
	if (!ret) {
		rl.fbuf = vmalloc(LK_RAM_TEXT);
		if (!rl.fbuf) {
			iounmap(rl.base);
			rl.base = NULL;
			vfree(rl.buf);
			rl.buf = NULL;
			ret = -ENOMEM;
		}
	}
	if (ret && !rl.feeding)
		return ret;
	if (!ret) {
		if (ks.always_kmsg_dump)
			*ks.always_kmsg_dump = true;
		lk_ram_log(LK_SLOT_LOAD, LK_R_LOAD, "new: module loaded");
		rl.dumper_on = !kmsg_dump_register(&lk_dumper);
		lk_hook();
	} else {
		pr_warn(LK "no RAM log (%d); the watchdog is still fed\n", ret);
	}
	rl.thread = kthread_run(lk_ram_thread, NULL, "lkx_ram");
	if (IS_ERR(rl.thread))
		rl.thread = NULL;
	if (rl.base)
		pr_info(LK "ram log on: dumper %d, always_kmsg_dump %d, power off -> restart (prepare %s, PM notifier %s), "
			"thread %d\n", rl.dumper_on, ks.always_kmsg_dump ? *ks.always_kmsg_dump : -1,
			ks.power_off_prepare ? "set aside" : "not found", rl.pm_nb ? "set aside" : "not found",
			!!rl.thread);
	if (rl.feeding && !rl.thread)
		pr_err(LK "wdt: no thread, NOT fed: the watchdog resets in 20 s\n");
	return 0;
}

static int lk_snap_set(const char *val, const struct kernel_param *kp)
{
	char note[24];

	if (!rl.base || !rl.buf)
		return -ENODEV;
	snprintf(note, sizeof(note), "probe: %s", val);
	mutex_lock(&rl.lock);
	lk_ram_log(rl.snaps++ ? LK_SLOT_PROBE : LK_SLOT_PROBE1, LK_R_PROBE, note);
	mutex_unlock(&rl.lock);
	return 0;
}

static const struct kernel_param_ops lk_snap_ops = {
	.set = lk_snap_set,
	.get = param_get_bool,
};
static bool ramsnap;
module_param_cb(ramsnap, &lk_snap_ops, &ramsnap, 0200);
MODULE_PARM_DESC(ramsnap, "write a word: snapshot of the kernel log into the RAM log area now");

static int lk_wr(struct file *f, loff_t *pos, const void *p, size_t n)
{
	ssize_t r = kernel_write(f, p, n, pos);

	return r == n ? 0 : -EIO;
}

/* stock (ramread=PATH): every slot to the file, then out */
static int lk_ram_read(void)
{
	char line[320];
	struct file *f;
	loff_t pos = 0;
	int s, n, ret;

	ret = lk_ram_map();
	if (ret)
		return ret;
	f = filp_open(ramread, O_WRONLY | O_CREAT | O_TRUNC, 0644);
	if (IS_ERR(f)) {
		ret = PTR_ERR(f);
		pr_err(LK "%s: %d\n", ramread, ret);
		goto out;
	}
	n = snprintf(line, sizeof(line), "lumen_kexec ram log, area %#lx, read at uptime %u.%03u s\n", ram,
		     lk_uptime_ms() / 1000, lk_uptime_ms() % 1000);
	ret = lk_wr(f, &pos, line, n);
	for (s = 0; !ret && s < LK_SLOT_CANARY; s++) {
		struct lk_ram_hdr h;
		int ok, crc_ok = 0;

		memcpy_fromio(&h, rl.base + s * LK_RAM_SLOT, sizeof(h));
		ok = lk_hdr_ok(&h, s);
		if (ok) {
			memcpy_fromio(rl.buf, rl.base + s * LK_RAM_SLOT + LK_RAM_HDR, h.len);
			crc_ok = lk_crc(rl.buf, h.len) == h.crc;
		}
		n = lk_hdr_line(line, sizeof(line), s, &h, ok, crc_ok);
		pr_info(LK "%s", line);
		ret = lk_wr(f, &pos, line, n);
		if (!ret && ok)
			ret = lk_wr(f, &pos, rl.buf, h.len);
		if (!ret && ok)
			ret = lk_wr(f, &pos, "\n", 1);
	}
	if (!ret) {
		u32 bad, bits, first;

		memcpy_fromio(rl.buf, rl.base + LK_SLOT_CANARY * LK_RAM_SLOT, LK_RAM_TEXT);
		lk_canary_check((const u32 *)rl.buf, LK_RAM_TEXT / 4, &bad, &bits, &first);
		n = snprintf(line, sizeof(line), "=== slot 7 canary: %u of %u words differ, %u bits flipped, first bad word "
			     "%u (all differ = RAM not kept or never written; few = RAM kept)\n", bad, (u32)(LK_RAM_TEXT / 4), bits,
			     first);
		pr_info(LK "%s", line);
		ret = lk_wr(f, &pos, line, n);
	}
	filp_close(f, NULL);
	if (!ret)
		ret = -ECANCELED;
out:
	iounmap(rl.base);
	rl.base = NULL;
	vfree(rl.buf);
	rl.buf = NULL;
	return ret;
}

static int lk_probe(void)
{
	phys_addr_t t = virt_to_phys((void *)ks.text), e = virt_to_phys((void *)ks.end);

	pr_info(LK "running kernel %pa .. %pa (PAGE_OFFSET %08lx)\n", &t, &e, (unsigned long)PAGE_OFFSET);
	pr_info(LK "saved_command_line: %s\n", *ks.saved_command_line);
	lk_show_cpus();
	lk_facts();
	lk_show_fdt("live", lk_live_fdt());
	pr_info(LK "relocation code %zu bytes, prepare=%s\n", (size_t)(lk_reloc_end - lk_reloc), prepare);
	if (!lk_wdt_map())
		lk_wdt_show("old kernel");
	if (upll_on && !lk_upll_map()) {
		iounmap(upll_base);
		upll_base = NULL;
	}
	if (utmi_on && !lk_utmi_map())
		lk_utmi_unmap();	/* v7: read only, printed */
	if (optee_off)
		lk_tee_check("probe");	/* v8: read only, printed */
	if (mma_keep)
		lk_mma_find();	/* v9: read only, printed */
	lk_keep_report();
	return -ECANCELED;
}

static int lk_load(void)
{
	void *kbuf = NULL, *ibuf = NULL, *dbuf = NULL, *fdt = NULL;
	size_t klen = 0, ilen = 0, dlen = 0, flen = 0;
	const void *src;
	phys_addr_t k0, kend;
	u32 magic = 0;
	int ret, i;

	if (strcmp(prepare, "restart") && strcmp(prepare, "devices") && strcmp(prepare, "keepmmc") &&
	    strcmp(prepare, "none")) {
		pr_err(LK "prepare=%s: restart, devices, keepmmc or none\n", prepare);
		return -EINVAL;
	}
	if (!strcmp(prepare, "keepmmc")) {
		ret = lk_keep_report();
		if (ret)
			return ret;
	}
	if (optee_off) {
		ret = lk_tee_check("load");	/* v8: nothing called at the load */
		if (ret)
			return ret;
	}
	if (mma_keep) {
		ret = lk_mma_find();
		if (ret)
			return ret;
	}
	if (wdt && (wdt < 20 || wdt > 60)) {
		pr_err(LK "wdt=%u: 20..60 seconds, or 0\n", wdt);
		return -EINVAL;
	}
	if (wdt) {
		ret = lk_wdt_map();
		if (ret)
			return ret;
		lk_wdt_show("old kernel");
		pr_info(LK "wdt: at the start a watchdog that is on gets a %u s limit\n", wdt);
	}
	if (upll_on) {
		ret = lk_upll_map();
		if (ret)
			return ret;
	}
	if (utmi_on) {
		ret = lk_utmi_map();
		if (ret)
			return ret;
	}
	ret = lk_read(kernel, &kbuf, &klen, READING_KEXEC_IMAGE);
	if (!ret && initrd)
		ret = lk_read(initrd, &ibuf, &ilen, READING_KEXEC_INITRAMFS);
	if (!ret && dtb)
		ret = lk_read(dtb, &dbuf, &dlen, READING_UNKNOWN);
	if (ret)
		goto out;
	if (klen > 0x28)
		magic = le32_to_cpup((__le32 *)(kbuf + 0x24));
	src = dbuf ? dbuf : lk_live_fdt();
	if (!src || fdt_check_header(src)) {
		pr_err(LK "no device tree (%s)\n", dbuf ? "dtb= is not one" : "none live: give dtb=");
		ret = -EINVAL;
		goto out;
	}

	k0 = virt_to_phys((void *)ks.text) & PAGE_MASK;
	kend = max_t(phys_addr_t, virt_to_phys((void *)ks.end), k0 + klen);
	im.seg[0] = (struct lk_seg){ "kernel", k0, klen };
	im.seg[1] = (struct lk_seg){ "initrd", initrd_at ? initrd_at : ALIGN(kend + SZ_16M, SZ_1M), ilen };
	fdt = lk_make_fdt(src, im.seg[1].dest, ilen, &flen);
	if (!fdt) {
		ret = -EINVAL;
		goto out;
	}
	im.seg[2] = (struct lk_seg){ "dtb", dtb_at ? dtb_at : ALIGN(im.seg[1].dest + ilen + SZ_1M, SZ_1M), flen };
	im.nseg = 3;
	for (i = 0; i < im.nseg; i++) {
		if (im.seg[i].dest & ~PAGE_MASK) {
			pr_err(LK "%s at %pa is not page aligned\n", im.seg[i].what, &im.seg[i].dest);
			ret = -EINVAL;
			goto out;
		}
		if (i && (ret = lk_check_ram(&im.seg[i])))
			goto out;
		pr_info(LK "%-6s %pa .. +%zu\n", im.seg[i].what, &im.seg[i].dest, im.seg[i].len);
	}
	for (i = 0; i < im.nseg; i++) {
		int j;

		for (j = 0; j < mma_runs; j++)
			if (mma_run[j].pa < im.seg[i].dest + PAGE_ALIGN(im.seg[i].len) && im.seg[i].dest < mma_run[j].pa + mma_run[j].len) {
				pr_err(LK "mma: a video buffer lies where %s goes: refused\n", im.seg[i].what);
				ret = -EBUSY;
				goto out;
			}
		for (j = i + 1; j < im.nseg; j++)
			if (im.seg[i].len && im.seg[j].len && im.seg[i].dest < im.seg[j].dest + PAGE_ALIGN(im.seg[j].len)
			    && im.seg[j].dest < im.seg[i].dest + PAGE_ALIGN(im.seg[i].len)) {
				pr_err(LK "%s and %s overlap\n", im.seg[i].what, im.seg[j].what);
				ret = -EINVAL;
				goto out;
			}
	}
	pr_info(LK "kernel is %s (word 0x24 %08x)\n", magic == LK_ZIMAGE_MAGIC ? "a zImage" : "an Image", magic);
	lk_show_cpus();
	lk_facts();
	lk_show_fdt("live", src);
	lk_show_fdt("new", fdt);

	/* the list and the control page, then the copies */
	{
		struct page *first = lk_alloc();

		im.control = lk_alloc();
		if (!first || !im.control) {
			ret = -ENOMEM;
			goto out;
		}
		im.head = page_to_phys(first);
		im.entry = page_address(first);
		im.last = im.entry + PAGE_SIZE / sizeof(unsigned long) - 1;
	}
	ret = lk_copy(&im.seg[0], kbuf);
	if (!ret && ilen)
		ret = lk_copy(&im.seg[1], ibuf);
	if (!ret)
		ret = lk_copy(&im.seg[2], fdt);
	if (!ret)
		ret = lk_add(IND_DONE);
	if (ret)
		goto out;
	im.entry_pa = k0;
	im.dtb_pa = im.seg[2].dest;
	im.ready = true;
	if (ram && lk_ram_map())
		pr_warn(LK "no RAM log for this start\n");
	pr_info(LK "ready: entry %pa, device tree %pa, list %pa, control %pa; prepare=%s\n", &im.entry_pa, &im.dtb_pa,
		&im.head, &(phys_addr_t){ page_to_phys(im.control) }, prepare);
	pr_info(LK "start: echo 1 > /sys/module/lumen_kexec/parameters/start\n");
out:
	kfree(fdt);
	vfree(kbuf);
	vfree(ibuf);
	vfree(dbuf);
	if (ret)
		lk_free();
	return ret;
}

static void lk_cpus_up(void)
{
	int cpu;

	for_each_present_cpu(cpu)
		if (!cpu_online(cpu))
			cpu_up(cpu);
}

/* v8: OP-TEE's cache returned first (optee_off), then every secondary CPU offline, the caller on CPU 0; on a refusal
 * they all come back and so does the cache */
static int lk_offline(void)
{
	int cpu, ret;

	ret = lk_tee_off();
	if (ret)
		return ret;
	ret = set_cpus_allowed_ptr(current, cpumask_of(0));
	if (ret) {
		lk_tee_on();
		return ret;
	}
	for_each_online_cpu(cpu) {
		if (cpu == 0)
			continue;
		ret = cpu_down(cpu);
		if (ret) {
			pr_err(LK "cpu%d stays online (%d): not started\n", cpu, ret);
			lk_cpus_up();
			lk_tee_on();
			return ret;
		}
	}
	if (num_online_cpus() != 1 || raw_smp_processor_id() != 0) {
		pr_err(LK "still %u CPUs online / on cpu%d: not started\n", num_online_cpus(), raw_smp_processor_id());
		lk_cpus_up();
		lk_tee_on();
		return -EBUSY;
	}
	pr_info(LK "secondary CPUs offline, running on cpu0\n");
	return 0;
}

static int lk_go(void)
{
	void *code;
	bool wdt_on;
	int ret;

	if (!im.ready)
		return -ENOEXEC;
	/* 1. one CPU: the only step that can still be undone, so it goes first */
	ret = lk_offline();
	if (ret)
		return ret;
	pr_emerg(LK "starting the new kernel (prepare=%s, r1 %08x, r2 %pa, entry %pa, ram log %s, wdt %u, optee cache %s)\n",
		 prepare, __machine_arch_type, &im.dtb_pa, &im.entry_pa, rl.base ? "on" : "off", wdt,
		 !optee_off ? "untouched" : lt.off ? "disabled" : "ON");
	wdt_on = wdt && wdt_base && lk_wdt_limit();
	if (wdt_on)
		lk_wdt_set(wdt);	/* device_shutdown gets the same time as the new kernel; gmpf may still run */
	if (rl.base)
		lk_ram_old_prepare();
	/* 2. devices, as kernel_kexec() does (restart) or without the reboot notifiers (devices); nothing printed after */
	if (!strcmp(prepare, "restart")) {
		ks.restart_prepare(NULL);
	} else if (!strcmp(prepare, "devices")) {
		system_state = SYSTEM_RESTART;
		if (ks.umh_disable)
			ks.umh_disable(2);	/* UMH_DISABLED */
		ks.device_shutdown();
	} else if (!strcmp(prepare, "keepmmc")) {
		system_state = SYSTEM_RESTART;
		if (ks.umh_disable)
			ks.umh_disable(2);
		lk_shutdown_keep_mmc();
	}
	/* 3. the relocation code into the control page, then soft_restart() into it */
	local_irq_disable();
	if (upll_base)
		lk_upll_on();	/* v6: the USB UPLL as MBOOT hands it over (the vendor ehci shutdown switched it off) */
	if (utmi_on)
		lk_utmi_on();	/* v7: the UTMI of ehci-3/-4 as MBOOT hands it over (the vendor shutdown powered it down) */
	if (wdt_on)
		lk_wdt_set(wdt);	/* the new kernel starts with the full wdt seconds */
	if (rl.base) {
		if (upll_base)
			scnprintf(upll_note, sizeof(upll_note), "old: jump upll %02x>%02x", upll_before, upll_after);
		if (utmi_on) {
			int n = scnprintf(jump_note, sizeof(jump_note), "%s", upll_base ? upll_note : "old: jump");
			int j;

			for (j = 0; j < LK_UTMI_N; j++)
				if (utmi_base[j])
					n += scnprintf(jump_note + n, sizeof(jump_note) - n, " u%u %02x%02x>%02x%02x%s",
						       lk_utmi_port[j], utmi_before[j][0], utmi_before[j][1],
						       utmi_after[j][0], utmi_after[j][1], utmi_done[j] ? "" : "-");
			lk_ram_log(LK_SLOT_OLD, LK_R_JUMP, jump_note);
		} else {
			lk_ram_log(LK_SLOT_OLD, LK_R_JUMP, upll_base ? upll_note : "old: at the jump");
		}
	}
	code = page_address(im.control);
	memcpy(code, lk_reloc, lk_reloc_end - lk_reloc);
	*LK_WORD(code, lk_reloc_list) = im.head;
	*LK_WORD(code, lk_reloc_start) = im.entry_pa;
	*LK_WORD(code, lk_reloc_mach) = __machine_arch_type;
	*LK_WORD(code, lk_reloc_dtb) = im.dtb_pa;
	ks.soft_restart(page_to_phys(im.control));
	return -EIO;	/* not reached */
}

static int lk_start_set(const char *val, const struct kernel_param *kp)
{
	bool go;
	int ret = kstrtobool(val, &go);

	if (ret || !go)
		return ret;
	return lk_go();
}

static const struct kernel_param_ops lk_start_ops = {
	.set = lk_start_set,
	.get = param_get_bool,
};
static bool start;
module_param_cb(start, &lk_start_ops, &start, 0200);
MODULE_PARM_DESC(start, "write 1 to start the prepared kernel");

static int lk_offline_set(const char *val, const struct kernel_param *kp)
{
	bool off;
	int ret = kstrtobool(val, &off);

	if (ret)
		return ret;
	if (!off) {
		lk_cpus_up();
		lk_tee_on();	/* v8: a refusal */
		return 0;
	}
	return im.ready ? lk_offline() : -ENOEXEC;
}

static const struct kernel_param_ops lk_offline_ops = {
	.set = lk_offline_set,
	.get = param_get_bool,
};
static bool offline;
module_param_cb(offline, &lk_offline_ops, &offline, 0200);
MODULE_PARM_DESC(offline, "write 1 to take the secondary CPUs offline before the start, 0 to bring them back");

static int __init lk_init(void)
{
	int ret;

	INIT_LIST_HEAD(&im.pages);
	mutex_init(&rl.lock);
	lk_layout_check();
	ret = lk_symbols();
	if (ret)
		return ret;
	if (ramread) {
		ret = lk_ram_read();
		if (!lk_wdt_map())
			lk_wdt_show("stock, after the test");	/* read only: was the last reset the watchdog's? */
	} else if (ramlog) {
		ret = lk_ram_start();
	} else if (probe) {
		ret = lk_probe();
	} else if (!kernel) {
		pr_err(LK "kernel= is required (or probe=1)\n");
		ret = -EINVAL;
	} else {
		ret = lk_load();
	}
	if (ret && wdt_base) {
		iounmap(wdt_base);
		wdt_base = NULL;
	}
	if (ret && upll_base) {
		iounmap(upll_base);
		upll_base = NULL;
	}
	if (ret)
		lk_utmi_unmap();
	return ret;
}

static void __exit lk_exit(void)
{
	if (rl.thread)
		kthread_stop(rl.thread);
	lk_tee_on();	/* v8: removed without a jump after tee_off */
	lk_unhook();
	if (rl.dumper_on)
		kmsg_dump_unregister(&lk_dumper);
	if (rl.base)
		iounmap(rl.base);
	if (wdt_base)
		iounmap(wdt_base);
	if (upll_base)
		iounmap(upll_base);
	lk_utmi_unmap();
	vfree(rl.buf);
	vfree(rl.fbuf);
	lk_free();
}

module_init(lk_init);
module_exit(lk_exit);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Start another kernel from the XGIMI Play 6 stock kernel (kexec without CONFIG_KEXEC), v9 RAM log + watchdog + keepmmc + upll_on + utmi_on + optee_off + mma_keep");
