// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The buffer into which the vendor captures a frame. Its driver takes only memory that MediaTek's own unit can address, and the allocator of the
 * vendor picks that by the usage: a buffer for a rare look of the processor came from the wrong heap, and every capture failed.
 */
public final class VssBufferTest {
    private static final long CPU_READ_RARELY = 0x2, GPU_SAMPLED = 0x100;

    /** The rule of the vendor's allocator on this chip. */
    private static String heap(long usage) {
        long protectedBuffer = 1L << 14, vendor = 1L << 58, display = 0x1000 | 0x2000000 | 0x800;
        boolean often = (usage & 0xf) == 3;
        if ((usage & protectedBuffer) != 0) return "system-uncached";
        if ((usage & vendor) != 0) return "mtk_nullmem_1";
        if (((usage | usage << 3 & 0x2000000) & display) != 0) return often ? "mtk_mali_gop" : "mtk_mali_gop_uncached";
        return often ? "system" : "system-uncached";
    }

    @Test
    void theBufferComesFromAHeapThatTheCaptureCanAddress() {
        assertThat(VssBuffer.plainHeap(heap(CPU_READ_RARELY | GPU_SAMPLED))).isTrue();
        assertThat(heap(VssBuffer.USAGE)).isEqualTo("mtk_mali_gop_uncached");
        assertThat(VssBuffer.plainHeap(heap(VssBuffer.USAGE))).isFalse();
    }

    @Test
    void theHeapIsReadFromTheBufferItself() {
        assertThat(VssBuffer.heapOf("pos:\t0\nsize:\t921600\nexp_name:\tsystem-uncached\n")).isEqualTo("system-uncached");
        assertThat(VssBuffer.heapOf("exp_name:\tmtk_iommu\nname:\tmtk_mali_gop_uncached\n")).isEqualTo("mtk_mali_gop_uncached");
        assertThat(VssBuffer.heapOf("size:\t1\n")).isNull();
        assertThat(VssBuffer.heapOf(null)).isNull();
        for (String plain : new String[] {"system", "system-uncached"}) assertThat(VssBuffer.plainHeap(plain)).isTrue();
        assertThat(VssBuffer.plainHeap(null)).isFalse();
    }
}
