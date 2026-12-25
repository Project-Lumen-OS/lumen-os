// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

/**
 * Where the frame capture's buffer must live (VssFrames). The engine writes through MediaTek's IOMMU, which gives an
 * address (MDIOMMU_IOC_GETIOVA) only for a dma-buf of its own heaps (mtk_iommu.ko: "dmabuf magic ... is not below to
 * dma-heaps"); the stock client takes mtk_dip_capture_uncached (libvsscapture.so DmaBuffer::allocate). The stock gralloc
 * of every MT9681 line (allocator-V1-arm.so: X50 and TITAN 1.2.99 and 1.3.38, the 32-bit RS30, MIRA and G0171 build)
 * puts a buffer with the composer usage into mtk_mali_gop_uncached, the IOMMU heap of every window buffer, and a CPU and
 * GPU only buffer into system-uncached, which the IOMMU refuses: the TITAN beta22 log had "MDIOMMU_IOC_GETIOVA failed",
 * "invalid phyBufIova" and captureOneSync 3 on every frame. Plain Java: the host tests hold it to the stock rule.
 */
final class VssBuffer {
    private VssBuffer() {}

    /**
     * android.hardware.HardwareBuffer USAGE_CPU_READ_RARELY (0x2) | USAGE_GPU_SAMPLED_IMAGE (0x100) |
     * USAGE_COMPOSER_OVERLAY (0x800): uncached like the stock heap, so the engine's writes are read without a flush.
     */
    static final long USAGE = 0x2L | 0x100L | 0x800L;
    /** The AOSP heaps the IOMMU never maps (a buffer there fails every capture). */
    private static final String[] PLAIN_HEAPS = {"system", "system-uncached"};

    /** A dma-buf's heap from its fdinfo: the name the allocator gave it, else its exporter; null when neither. */
    static String heapOf(String fdinfo) {
        if (fdinfo == null) return null;
        String name = null, exp = null;
        for (String line : fdinfo.split("\n")) {
            String[] kv = line.split(":", 2);
            if (kv.length < 2) continue;
            if (kv[0].trim().equals("name")) name = kv[1].trim();
            else if (kv[0].trim().equals("exp_name")) exp = kv[1].trim();
        }
        return name != null && !name.isEmpty() ? name : exp != null && !exp.isEmpty() ? exp : null;
    }

    /** True for a heap the IOMMU never maps; an unknown heap is tried (the capture's own answer decides). */
    static boolean plainHeap(String heap) {
        if (heap == null) return false;
        for (String h : PLAIN_HEAPS) if (h.equals(heap)) return true;
        return false;
    }
}
