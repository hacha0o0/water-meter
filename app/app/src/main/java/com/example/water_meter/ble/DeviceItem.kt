package com.example.water_meter.ble

/** 扫描到的一台设备。 */
data class DeviceItem(
    val address: String,
    val name: String,
    val rssi: Int,
    val deviceNumber: Int?,
    val rawScan: ByteArray
)
