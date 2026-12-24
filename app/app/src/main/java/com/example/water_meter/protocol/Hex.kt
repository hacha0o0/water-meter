package com.example.water_meter.protocol

/** 字节数组与十六进制字符串互转。 */
fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }

fun hexToBytes(hex: String): ByteArray {
    val s = hex.filter { it.isLetterOrDigit() }
    if (s.length < 2) return ByteArray(0)
    return ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}
