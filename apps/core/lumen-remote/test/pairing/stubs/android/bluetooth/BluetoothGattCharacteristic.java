// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.bluetooth;
public class BluetoothGattCharacteristic {
    private final java.util.UUID id;
    final String value;
    BluetoothGattCharacteristic(java.util.UUID id, String value) { this.id = id; this.value = value; }
    public java.util.UUID getUuid() { return id; }
}
