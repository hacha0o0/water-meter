package com.example.water_meter.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.example.water_meter.protocol.Protocol
import java.util.ArrayDeque

/**
 * 单个 BLE 连接的封装：连接、发现 FFF0/FFF1、开启通知、串行写队列、断开释放。
 * 所有回调都在主线程。
 */
class BleClient(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onReady()
        fun onNotify(data: ByteArray)
        fun onDisconnected()
        fun onError(message: String)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private val queue = ArrayDeque<ByteArray>()
    private var writing = false
    private var closed = false
    private var ready = false

    private val writeWatchdog = Runnable {
        if (writing) {
            writing = false
            nextWrite()
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (closed) return@post
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        if (status == BluetoothGatt.GATT_SUCCESS) {
                            g.discoverServices()
                        } else {
                            listener.onError("连接失败，状态码 $status")
                        }
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        ready = false
                        listener.onDisconnected()
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (closed) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    listener.onError("发现服务失败：$status")
                    return@post
                }
                val service = g.getService(Protocol.SERVICE_UUID)
                val ch = service?.getCharacteristic(Protocol.CHAR_UUID)
                if (ch == null) {
                    listener.onError("未找到 FFF0 服务或 FFF1 特征")
                    return@post
                }
                writeCharacteristic = ch
                g.setCharacteristicNotification(ch, true)
                val cccd = ch.getDescriptor(Protocol.CCCD_UUID)
                if (cccd != null) {
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    g.writeDescriptor(cccd)
                } else {
                    ready = true
                    listener.onReady()
                }
            }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            handler.post {
                if (closed) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    ready = true
                    listener.onReady()
                } else {
                    listener.onError("开启通知失败：$status")
                }
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            val value = characteristic.value ?: return
            val copy = value.copyOf()
            handler.post {
                if (!closed) listener.onNotify(copy)
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            val copy = value.copyOf()
            handler.post {
                if (!closed) listener.onNotify(copy)
            }
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            handler.post {
                handler.removeCallbacks(writeWatchdog)
                writing = false
                if (!closed && status != BluetoothGatt.GATT_SUCCESS) {
                    listener.onError("写入失败：$status")
                }
                nextWrite()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        closed = false
        ready = false
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            listener.onError("connectGatt 返回空")
        }
    }

    /** 追加一帧到写队列，串行发送。 */
    fun write(data: ByteArray) {
        queue.addLast(data)
        nextWrite()
    }

    @SuppressLint("MissingPermission")
    private fun nextWrite() {
        if (writing || closed) return
        val g = gatt ?: return
        val ch = writeCharacteristic ?: return
        val data = queue.pollFirst() ?: return
        writing = true
        val writeType =
            if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, data, writeType)
            } else {
                ch.writeType = writeType
                ch.value = data
                g.writeCharacteristic(ch)
            }
            handler.removeCallbacks(writeWatchdog)
            handler.postDelayed(writeWatchdog, 800)
        } catch (e: SecurityException) {
            writing = false
            listener.onError("缺少蓝牙连接权限")
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        if (closed) return
        closed = true
        ready = false
        handler.removeCallbacksAndMessages(null)
        queue.clear()
        writing = false
        writeCharacteristic = null
        val g = gatt
        gatt = null
        if (g != null) {
            try {
                g.disconnect()
            } catch (_: Exception) {
            }
            try {
                g.close()
            } catch (_: Exception) {
            }
        }
    }
}
