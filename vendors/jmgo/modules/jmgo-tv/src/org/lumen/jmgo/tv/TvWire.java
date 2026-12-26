// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

/** The transactions that Lumen sends to the TV service (data: vendors/jmgo/hal-tables/tvapi/transactions.tsv, which says how each one is laid out). */
enum TvWire {
    /** The service hands out its parts by name. */
    PART("IMtkTvApi", "getExtensionService", 1),
    GET("IMtkTvApiConfig", "config_get_value", 3),
    SET("IMtkTvApiConfig", "config_set_value", 4),
    /** Every stable interface has it. */
    VERSION("IMtkTvApiConfig", "getInterfaceVersion", 0x00FFFFFF);

    private static final String PACKAGE = "vendor.mediatek.api.mtktvapi.";

    final String part;
    final String method;
    final int code;

    TvWire(String part, String method, int code) {
        this.part = part;
        this.method = method;
        this.code = code;
    }

    String descriptor() { return PACKAGE + part; }
}
