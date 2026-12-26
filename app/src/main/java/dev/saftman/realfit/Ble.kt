package dev.saftman.realfit

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.UUID

fun uuid(id: Int): UUID = UUID.fromString("%08x-0000-1000-8000-00805f9b34fb".format(id))

data class Packet(val id: Int, val bytes: ByteArray)

@SuppressLint("MissingPermission") // Permission gate in MainActivity, disconnect on revocation.
class Link : BluetoothGattCallback() {
    private lateinit var gatt: BluetoothGatt
    private val complete = Channel<Boolean>(8)
    private val events = Channel<Packet>(128)
    var mtu = 23
        private set

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
        if (status == 0 && state == BluetoothProfile.STATE_CONNECTED) complete.trySend(true)
        else if (status != 0 || state == BluetoothProfile.STATE_DISCONNECTED) {
            complete.close()
            events.close()
        }
    }

    override fun onMtuChanged(g: BluetoothGatt, value: Int, status: Int) {
        if (status == 0) mtu = value
        complete.trySend(true)
    }
    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
        complete.trySend(status == 0)
    }
    override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
        complete.trySend(status == 0)
    }
    override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
        complete.trySend(status == 0)
    }
    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
        if (events.trySend(Packet((c.uuid.mostSignificantBits ushr 32).toInt(), value)).isFailure)
            events.close()
    }

    private suspend fun await(started: Boolean) {
        check(started && withTimeout(12000) { complete.receive() })
    }

    suspend fun open(context: Context, device: BluetoothDevice, service: Int, vararg ids: Int) {
        gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE)
        await(true)
        if (service == 0xfe95 && gatt.requestMtu(247)) await(true)
        await(gatt.discoverServices())
        val profile = requireNotNull(gatt.getService(uuid(service)))
        for (id in ids) {
            val c = requireNotNull(profile.getCharacteristic(uuid(id)))
            check(gatt.setCharacteristicNotification(c, true))
            val d = requireNotNull(c.getDescriptor(uuid(0x2902)))
            val value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            await(gatt.writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS)
        }
    }

    suspend fun send(id: Int, data: ByteArray) {
        val c = gatt.getService(uuid(0xfe95)).getCharacteristic(uuid(id))
        val mode = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        await(gatt.writeCharacteristic(c, data, mode) == BluetoothStatusCodes.SUCCESS)
    }

    suspend fun next(timeout: Long = 12000) = withTimeout(timeout) { events.receive() }

    fun close() {
        if (::gatt.isInitialized) runCatching { gatt.close() }
    }
}
