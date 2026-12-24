package com.example.water_meter.protocol

import java.security.SecureRandom
import java.util.Calendar
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 水控表 BLE 协议。
 * 帧结构（20 字节）：[0]=0x03 [1]=命令字 [2..17]=16 字节载荷 [18..19]=CRC16-XMODEM(小端，明文)。
 * 除握手命令（0x0F）用 tokenKey 加密外，其余命令都用会话 key 加密；加密只作用于 [2..17]。
 */
object Protocol {
    val SERVICE_UUID: UUID = UUID.fromString("0000FFF0-0000-1000-8000-00805F9B34FB")
    val CHAR_UUID: UUID = UUID.fromString("0000FFF1-0000-1000-8000-00805F9B34FB")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    /** 固定前缀 "ZSKJ-SKJ" */
    private val PREFIX = byteArrayOf(0x5A, 0x53, 0x4B, 0x4A, 0x2D, 0x53, 0x4B, 0x4A)
    private val random = SecureRandom()

    const val CMD_UNIT_PRICE = 0x01
    const val CMD_USER_DATA = 0x02
    const val CMD_END_USE = 0x03
    const val CMD_ON_OFF = 0x04
    const val CMD_HISTORY = 0x06
    const val CMD_TOKEN = 0x0F
    const val CMD_OVER_USER_DATA = 0x87

    val ERROR_MESSAGES: Map<Int, String> = mapOf(
        1 to "数据头错误",
        2 to "数据长度错误",
        3 to "机器编号错误",
        4 to "数据校验CRC错误",
        9 to "数据结尾错误",
        12 to "不允许升级",
        13 to "设备正常在升级中",
        14 to "硬件版本错误",
        15 to "升级数据长度错误",
        16 to "升级数据CRC错误",
        17 to "升级数据包编号错误",
        18 to "升级文件总CRC错误",
        19 to "升级文件软件版本错误",
        20 to "秘钥过期",
        21 to "设备使用中",
        22 to "用户ID错误",
        23 to "服务ID错误",
        26 to "余额不足",
        27 to "消费数据错误",
        98 to "设备未注册",
        99 to "未知错误，无法识别的命令"
    )

    /** CRC16-XMODEM，结果按小端追加到帧尾（与小程序 crc16_xmodem.js 一致）。 */
    fun crc16Xmodem(data: ByteArray, length: Int = data.size): Int {
        var crc = 0
        for (i in 0 until length) {
            crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
            for (bit in 0 until 8) {
                crc = if (crc and 0x8000 != 0) ((crc shl 1) xor 0x1021) else (crc shl 1)
                crc = crc and 0xFFFF
            }
        }
        return crc and 0xFFFF
    }

    private fun aes(encrypt: Boolean, block: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES")
        )
        return cipher.doFinal(block)
    }

    /** 会话 key = "ZSKJ-SKJ" + 8 字节随机数（每字节 0~99），与小程序 initBle2 一致。 */
    fun newSessionKey(): ByteArray {
        val key = ByteArray(16)
        System.arraycopy(PREFIX, 0, key, 0, 8)
        for (i in 8 until 16) key[i] = random.nextInt(100).toByte()
        return key
    }

    /** 握手 key = "ZSKJ-SKJ" + 设备编号(小端 4 字节) + 广播数据前 4 字节。 */
    fun buildTokenKey(deviceNumber: Int, advertisData: ByteArray): ByteArray {
        val key = ByteArray(16)
        System.arraycopy(PREFIX, 0, key, 0, 8)
        key[8] = (deviceNumber and 0xFF).toByte()
        key[9] = ((deviceNumber shr 8) and 0xFF).toByte()
        key[10] = ((deviceNumber shr 16) and 0xFF).toByte()
        key[11] = ((deviceNumber shr 24) and 0xFF).toByte()
        for (i in 0 until 4) key[12 + i] = if (i < advertisData.size) advertisData[i] else 0
        return key
    }

    private fun frame(cmd: Int, payload: ByteArray, key: ByteArray): ByteArray {
        require(payload.size == 16) { "payload must be 16 bytes" }
        val f = ByteArray(20)
        f[0] = 0x03
        f[1] = cmd.toByte()
        System.arraycopy(payload, 0, f, 2, 16)
        val crc = crc16Xmodem(f, 18)
        f[18] = (crc and 0xFF).toByte()
        f[19] = ((crc shr 8) and 0xFF).toByte()
        val enc = aes(true, f.copyOfRange(2, 18), key)
        System.arraycopy(enc, 0, f, 2, 16)
        return f
    }

    /**
     * 握手：载荷 = 会话 key 后 8 字节 + 0,0 + 年月日时分秒。
     * 时间部分在小程序里先拼成 "YYMMDDhhmmss" 字符串再按十六进制解析，即 BCD 编码。
     */
    fun buildToken(sessionKey: ByteArray, tokenKey: ByteArray, calendar: Calendar): ByteArray {
        val p = ByteArray(16)
        System.arraycopy(sessionKey, 8, p, 0, 8)
        p[8] = 0
        p[9] = 0
        p[10] = bcd(calendar.get(Calendar.YEAR) % 100)
        p[11] = bcd(calendar.get(Calendar.MONTH) + 1)
        p[12] = bcd(calendar.get(Calendar.DAY_OF_MONTH))
        p[13] = bcd(calendar.get(Calendar.HOUR_OF_DAY))
        p[14] = bcd(calendar.get(Calendar.MINUTE))
        p[15] = bcd(calendar.get(Calendar.SECOND))
        return frame(CMD_TOKEN, p, tokenKey)
    }

    private fun bcd(v: Int): Byte = (((v / 10) shl 4) or (v % 10)).toByte()

    /** 0x01 单价/阶梯/脉冲/工作模式/超时。 */
    fun buildUnitPrice(
        workMode: Int, pulses: Int, waterVolume: Int, unitPrice: Int,
        ladderPrice0: Int, ladderPrice1: Int, ladderWater0: Int, ladderWater1: Int,
        outTime: Int, sessionKey: ByteArray
    ): ByteArray {
        val p = ByteArray(16)
        p[0] = workMode.toByte()
        p[1] = (pulses and 0xFF).toByte()
        p[2] = ((pulses shr 8) and 0xFF).toByte()
        p[3] = (waterVolume and 0xFF).toByte()
        p[4] = ((waterVolume shr 8) and 0xFF).toByte()
        p[5] = (unitPrice and 0xFF).toByte()
        p[6] = ((unitPrice shr 8) and 0xFF).toByte()
        p[7] = (ladderPrice0 and 0xFF).toByte()
        p[8] = ((ladderPrice0 shr 8) and 0xFF).toByte()
        p[9] = (ladderPrice1 and 0xFF).toByte()
        p[10] = ((ladderPrice1 shr 8) and 0xFF).toByte()
        p[11] = (ladderWater0 and 0xFF).toByte()
        p[12] = ((ladderWater0 shr 8) and 0xFF).toByte()
        p[13] = (ladderWater1 and 0xFF).toByte()
        p[14] = ((ladderWater1 shr 8) and 0xFF).toByte()
        p[15] = outTime.toByte()
        return frame(CMD_UNIT_PRICE, p, sessionKey)
    }

    /**
     * 0x02 用户数据：设备编号(4) + 用户ID(4) + 余额低16位(2) + 预消费低16位(2) + 余额高16位(2) + 0,0
     * 与小程序 sendUserData 的字节顺序保持一致。
     */
    fun buildUserData(deviceNumber: Int, userId: Int, balance: Int, prepay: Int, key: ByteArray): ByteArray {
        val p = ByteArray(16)
        putLe32(p, 0, deviceNumber)
        putLe32(p, 4, userId)
        p[8] = (balance and 0xFF).toByte()
        p[9] = ((balance shr 8) and 0xFF).toByte()
        p[10] = (prepay and 0xFF).toByte()
        p[11] = ((prepay shr 8) and 0xFF).toByte()
        p[12] = ((balance shr 16) and 0xFF).toByte()
        p[13] = ((balance shr 24) and 0xFF).toByte()
        return frame(CMD_USER_DATA, p, key)
    }

    /** 0x04 开阀(1)/关阀(0)。 */
    fun buildOnOff(deviceNumber: Int, userId: Int, on: Int, key: ByteArray): ByteArray {
        val p = ByteArray(16)
        putLe32(p, 0, deviceNumber)
        putLe32(p, 4, userId)
        p[8] = on.toByte()
        return frame(CMD_ON_OFF, p, key)
    }

    /** 0x03 结束用水。 */
    fun buildEndUse(deviceNumber: Int, userId: Int, key: ByteArray): ByteArray {
        val p = ByteArray(16)
        putLe32(p, 0, deviceNumber)
        putLe32(p, 4, userId)
        p[8] = 1
        return frame(CMD_END_USE, p, key)
    }

    /** 0x06 查询历史消费记录。 */
    fun buildHistory(deviceNumber: Int, userId: Int, key: ByteArray): ByteArray {
        val p = ByteArray(16)
        putLe32(p, 0, deviceNumber)
        putLe32(p, 4, userId)
        return frame(CMD_HISTORY, p, key)
    }

    /** 0x87 应答设备 0x07 请求。 */
    fun buildOverUserData(key: ByteArray): ByteArray = frame(CMD_OVER_USER_DATA, ByteArray(16), key)

    /** 解密收到的 20 字节响应（只解 [2..17]），返回 20 字节明文帧。 */
    fun decryptFrame(frame: ByteArray, key: ByteArray): ByteArray {
        if (frame.size < 20) return frame
        val out = frame.copyOf(20)
        val dec = aes(false, frame.copyOfRange(2, 18), key)
        System.arraycopy(dec, 0, out, 2, 16)
        return out
    }

    private fun putLe32(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte()
        b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }

    /** 从扫描原始广播字节里取出 AD 类型 0xFF（厂商自定义数据，含 2 字节厂商 ID）。 */
    fun extractManufacturerData(scanRecord: ByteArray): ByteArray {
        var i = 0
        while (i < scanRecord.size) {
            val len = scanRecord[i].toInt() and 0xFF
            if (len == 0) break
            if (i + len >= scanRecord.size) break
            val type = scanRecord[i + 1].toInt() and 0xFF
            if (type == 0xFF) return scanRecord.copyOfRange(i + 2, i + 1 + len)
            i += 1 + len
        }
        return ByteArray(0)
    }

    /**
     * 按设置取“广播数据前 4 字节”的来源：
     * 0 = 厂商数据（含 2 字节厂商 ID，默认，接近小程序 advertisData）
     * 1 = 厂商数据去掉 2 字节厂商 ID
     * 2 = 原始广播数据前 4 字节
     */
    fun advertisDataForToken(scanRecord: ByteArray, mode: Int): ByteArray {
        return when (mode) {
            1 -> extractManufacturerData(scanRecord).let {
                if (it.size > 2) it.copyOfRange(2, it.size) else ByteArray(0)
            }
            2 -> if (scanRecord.size >= 4) scanRecord.copyOfRange(0, 4) else scanRecord
            else -> extractManufacturerData(scanRecord)
        }
    }
}
