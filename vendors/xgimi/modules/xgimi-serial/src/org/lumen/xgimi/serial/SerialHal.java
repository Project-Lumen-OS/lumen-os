// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.serial;

/**
 * The vendor calls of the stock serial port control. The numbers are those of the MT9681 projectors (SystemManager 208..213, 218..221, 230); the T10 has the
 * same methods in IGmpf2 (vendors/xgimi/hal-tables/gmpf-hidl/t10-v1.6.3.tsv).
 */
public interface SerialHal {
    /** SystemManager 221 getConsoleEnable: the stock serial port control switch (SerialPortControlRepository). */
    boolean serialOn() throws Exception;

    /** SystemManager 220 setConsoleEnable (stock MiddleWareApi.setConsoleEnable, nothing else sent). */
    boolean serialOnSet(boolean on) throws Exception;

    /** SystemManager 209 getConsoleID: "group,number" as the vendor keeps it (stock V3SystemManager.getConsoleID). */
    String serialId() throws Exception;

    /** SystemManager 208 setConsoleID(group A..Z, number 0..20) (stock SerialPortControlRepository.setConsoleID). */
    boolean serialIdSet(String group, int number) throws Exception;

    /** SystemManager 211 / 213 / 219: the group reply, all reply and master mode switches of the page. */
    boolean serialFlag(SerialFlag flag) throws Exception;

    /** SystemManager 210 / 212 / 218, the stock page's writes. */
    boolean serialFlagSet(SerialFlag flag, boolean on) throws Exception;

    /** SystemManager 230 setConsoleCmd(cmd, value): stock MiddlewareManager's report of a menu change to the port. */
    boolean serialSync(int cmd, int value) throws Exception;
}
