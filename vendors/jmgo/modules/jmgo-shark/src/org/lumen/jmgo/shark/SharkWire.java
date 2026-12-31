// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

/**
 * The HIDL transaction codes of vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager that Lumen sends (data:
 * vendors/jmgo/hal-tables/shark/transactions.tsv, read from the stock proxy library of 1.1.52.6).
 */
public enum SharkWire {
    /** readSysfs(string path, string otherwise) generates (string value) */
    READ_SYSFS("readSysfs", 2),
    /** putString(uint32 module, uint32 id, string key, string value) generates (int32 ret) */
    PUT_STRING("putString", 3),
    /** getString(uint32 module, uint32 id, string key) generates (string value) */
    GET_STRING("getString", 4),
    /** putInt(uint32 module, uint32 id, string key, int32 value) generates (int32 ret) */
    PUT_INT("putInt", 5),
    /** getInt(uint32 module, uint32 id, string key) generates (int32 value) */
    GET_INT("getInt", 6),
    /** putIntArray(uint32 module, uint32 id, string key, vec<int32> values) generates (int32 ret) */
    PUT_INT_ARRAY("putIntArray", 7),
    /** getIntArray(uint32 module, uint32 id, string key, vec<int32> what) generates (vec<int32> values) */
    GET_INT_ARRAY("getIntArray", 8);

    public final String method;
    public final int code;

    SharkWire(String method, int code) {
        this.method = method;
        this.code = code;
    }
}
