// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d.mt7920;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * {@link Port} over the control endpoint of the chip, which belongs to nobody. So the driver of Android's Bluetooth keeps the chip meanwhile. Nothing here may ever claim an interface, set a
 * configuration or reset the device: that takes Bluetooth down.
 */
final class UsbPort implements Port {
    private static final int VENDOR = 0x0e8d, PRODUCT = 0x7961;
    private static final int FROM_CHIP = 0xC0, READ = 0x63, TO_CHIP = 0x40, WRITE = 0x66;
    private static final int TIMEOUT_MS = 1_000;

    /** The chip on the USB bus of this projector. The system user may open a device without asking. */
    record Usb(Context app) implements Bus {
        @Override public Port open() {
            UsbManager usb = app.getSystemService(UsbManager.class);
            if (usb != null) for (UsbDevice d : usb.getDeviceList().values()) {
                if (d.getVendorId() != VENDOR || d.getProductId() != PRODUCT) continue;
                UsbDeviceConnection c = usb.openDevice(d);
                if (c != null) return new UsbPort(c);
            }
            return null;
        }
    }

    private final UsbDeviceConnection chip;

    private UsbPort(UsbDeviceConnection chip) { this.chip = chip; }

    @Override public int read(int address) throws IOException {
        byte[] b = new byte[4];
        int got = transfer(FROM_CHIP, READ, address, b);
        if (got != b.length) throw new IOException(String.format("no answer at 0x%08x: %d", address, got));
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }

    @Override public void write(int address, int word) { transfer(TO_CHIP, WRITE, address, ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(word).array()); }

    private int transfer(int type, int request, int address, byte[] b) {
        if ((address & 3) != 0) throw new IllegalArgumentException(Integer.toHexString(address) + " is no word");
        return chip.controlTransfer(type, request, address >>> 16, address & 0xffff, b, b.length, TIMEOUT_MS);
    }

    @Override public void close() { chip.close(); }
}
