// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.put

/**
 * Who gets a packet of the remote control while Bluetooth audio runs in both directions (lineage/patches/bt/0006): with a wrong answer headphones lose their keys, and a
 * speaker with BlueZ hangs up. The function of Android stands in the patch as a whole, so it is taken from there, as it was and as it is, and compiled as C.
 */
class BluetoothPatchTest {
    @TempDir
    lateinit var dir: File

    private val change = File(System.getProperty("repository"), "lineage/patches/bt/0006-bt-avct-pid-with-both-a2dp-roles.patch").readLines().dropWhile { !it.startsWith("@@") }.drop(1)
    private val android = change.filterNot { it.startsWith("+") }.map { it.drop(1) }
    private val ours = change.filterNot { it.startsWith("-") }.map { it.drop(1) }

    /** What the receivers say about [packets], each in hexadecimal, when they come to [function]. */
    private fun heard(function: List<String>, vararg packets: String): List<String> {
        dir.put("avct.c", BEFORE + function.joinToString("\n") + BEHIND)
        assertEquals("", run("cc", "-std=gnu11", "-Wall", "-Werror", "avct.c", "-o", "avct"))
        return run("./avct", *packets).lines().filter { it.isNotEmpty() }
    }

    private fun run(vararg command: String): String {
        val process = ProcessBuilder(*command).directory(dir).redirectErrorStream(true).start()
        val said = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), said)
        return said
    }

    @Test
    fun `both receivers of the remote control get its packets`() {
        // a header byte, the number 110e, and behind them the message: a key of the headphones, and an answer about the volume
        assertEquals(listOf("0 gets label 1 cr 0: 00487c44", "2 gets label 1 cr 0: 00487c44", "found", "0 gets label 10 cr 1: 0c4800", "2 gets label 10 cr 1: 0c4800", "found"),
            heard(ours, "10110e00487c44", "a2110e0c4800"))
    }

    @Test
    fun `a packet for somebody else reaches nobody`() {
        assertEquals(listOf("nobody", "nobody"), heard(ours, "10112400", "1010110e"))
    }

    /** Without the repair no packet of the remote control has a receiver, and Android answers with a reject. */
    @Test
    fun `Android loses every packet`() {
        assertEquals(listOf("nobody", "nobody"), heard(android, "10110e00487c44", "a2110e0c4800"))
    }

    private companion object {
        /** As much of the stack as the function touches: two receivers on this link, one of another profile, one on another link. */
        const val BEFORE = """
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#define AVCT_HDR_LEN_SINGLE 3
#define AVCT_NUM_CONN 6
#define BT_HDR_SIZE (sizeof(BT_HDR))
#define BE_STREAM_TO_UINT16(u16, p) do { (u16) = (uint16_t)(((p)[0] << 8) | (p)[1]); (p) += 2; } while (0)
#define osi_malloc malloc
typedef struct { uint16_t event, len, offset, layer_specific; } BT_HDR;
typedef struct { int link; } tAVCT_LCB;
typedef struct { BT_HDR* p_buf; } tAVCT_LCB_EVT;
typedef struct {
  struct { uint16_t pid; void (*p_msg_cback)(uint8_t, uint8_t, uint8_t, BT_HDR*); } cc;
  tAVCT_LCB* p_lcb;
  uint8_t allocated;
} tAVCT_CCB;
static struct { tAVCT_CCB ccb[AVCT_NUM_CONN]; } avct_cb;
static uint8_t avct_ccb_to_idx(tAVCT_CCB* p_ccb) { return p_ccb - avct_cb.ccb; }
"""
        const val BEHIND = """
static void receiver(uint8_t handle, uint8_t label, uint8_t cr, BT_HDR* p_msg) {
  printf("%d gets label %d cr %d: ", handle, label, cr);
  for (int i = 0; i < p_msg->len; i++) printf("%02x", ((uint8_t*)(p_msg + 1))[p_msg->offset + i]);
  printf("\n");
  free(p_msg);
}
int main(int argc, char** argv) {
  static tAVCT_LCB here, there;
  avct_cb.ccb[0] = (tAVCT_CCB){{0x110e, receiver}, &here, 1};
  avct_cb.ccb[1] = (tAVCT_CCB){{0x1123, receiver}, &here, 1};
  avct_cb.ccb[2] = (tAVCT_CCB){{0x110e, receiver}, &here, 1};
  avct_cb.ccb[3] = (tAVCT_CCB){{0x110e, receiver}, &there, 1};
  avct_cb.ccb[4] = (tAVCT_CCB){{0x110e, receiver}, &here, 0};
  for (int a = 1; a < argc; a++) {
    BT_HDR* packet = calloc(1, sizeof(BT_HDR) + 64);
    packet->offset = 9;
    packet->len = strlen(argv[a]) / 2;
    uint8_t* p = (uint8_t*)(packet + 1) + packet->offset;
    for (int i = 0; i < packet->len; i++) { unsigned byte; sscanf(argv[a] + 2 * i, "%2x", &byte); p[i] = byte; }
    tAVCT_LCB_EVT event = {packet};
    puts(avct_msg_ind_for_src_sink_coexist(&here, &event, p[0] >> 4, (p[0] >> 1) & 1) ? "found" : "nobody");
    free(packet);
  }
  return 0;
}
"""
    }
}
