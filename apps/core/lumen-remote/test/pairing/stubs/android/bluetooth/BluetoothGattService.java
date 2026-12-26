// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.bluetooth;
/** Host stub: Device Information of a remote with its two revisions. */
public class BluetoothGattService {
    private final lumen.fake.World.Remote r;
    BluetoothGattService(lumen.fake.World.Remote r) { this.r = r; }
    public BluetoothGattCharacteristic getCharacteristic(java.util.UUID id) {
        String v = id.toString().startsWith("00002a26") ? r.firmware : id.toString().startsWith("00002a28") ? r.software : null;
        return v == null ? null : new BluetoothGattCharacteristic(id, v);
    }
}
