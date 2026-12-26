// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.bluetooth;
import lumen.fake.World;
public final class BluetoothGatt implements BluetoothProfile {
    public static final int GATT_SUCCESS = 0;
    private final World.Remote r;
    private final BluetoothGattCallback cb;
    public BluetoothGatt(World.Remote r, BluetoothGattCallback cb) { this.r = r; this.cb = cb; World.gattsOpen++; }
    public boolean discoverServices() { World.post(null, () -> cb.onServicesDiscovered(this, GATT_SUCCESS), 100); return true; }
    public BluetoothGattService getService(java.util.UUID id) { return id.toString().startsWith("0000180a") ? new BluetoothGattService(r) : null; }
    public boolean readCharacteristic(BluetoothGattCharacteristic c) {
        World.post(null, () -> cb.onCharacteristicRead(this, c, c.value.getBytes(java.nio.charset.StandardCharsets.UTF_8), GATT_SUCCESS), 100);
        return true;
    }
    public void close() { World.gattsOpen--; }
    public int getConnectionState(BluetoothDevice d) { return 0; }
}
