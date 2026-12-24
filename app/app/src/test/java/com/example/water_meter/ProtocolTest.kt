package com.example.water_meter

import com.example.water_meter.protocol.Protocol
import com.example.water_meter.protocol.hexToBytes
import com.example.water_meter.protocol.toHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/**
 * 协议参考向量由反编译的小程序 JS 逻辑逐字节对照得到：
 * - TOKEN 030FFB2B231C7ACC3E765D964AD0D2D3E0742178
 * - UNIT  03013CC2D7A1B156180BB5641533FC54881EC7AE
 * - USER  030237C10AAB52BBA3EF08DD617D2BB9AB002B24
 */
class ProtocolTest {

    private val session = "ZSKJ-SKJ".toByteArray() + byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
    private val tokenKey = "ZSKJ-SKJ".toByteArray() +
        byteArrayOf(0x40, 0xE2.toByte(), 0x01, 0x00) +
        byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte())

    @Test
    fun crc16XmodemMatchesJs() {
        val data = hexToBytes("030F0A141E28323C465000001A0C0F141E2D")
        assertEquals(0xA694, Protocol.crc16Xmodem(data, 18))
    }

    @Test
    fun tokenFrameMatchesJs() {
        val cal = Calendar.getInstance()
        cal.set(2026, Calendar.DECEMBER, 15, 21, 45, 30)
        cal.set(Calendar.MILLISECOND, 0)
        val frame = Protocol.buildToken(session, tokenKey, cal)
        assertEquals("030FFB2B231C7ACC3E765D964AD0D2D3E0742178", frame.toHex())
    }

    @Test
    fun unitPriceFrameMatchesJs() {
        val frame = Protocol.buildUnitPrice(32, 100, 1000, 400, 1, 2, 3, 4, 16, session)
        assertEquals("03013CC2D7A1B156180BB5641533FC54881EC7AE", frame.toHex())
    }

    @Test
    fun userDataFrameMatchesJs() {
        val frame = Protocol.buildUserData(123456, 99, 100, 1000, session)
        assertEquals("030237C10AAB52BBA3EF08DD617D2BB9AB002B24", frame.toHex())
    }

    @Test
    fun decryptFrameRestoresPlainPayload() {
        val frame = Protocol.buildUnitPrice(32, 100, 1000, 400, 1, 2, 3, 4, 16, session)
        val plain = Protocol.decryptFrame(frame, session)
        assertEquals(0x03, plain[0].toInt() and 0xFF)
        assertEquals(0x01, plain[1].toInt() and 0xFF)
        // 解密后 [2..17] 应等于明文载荷
        val expectedPayload = byteArrayOf(
            32, 100, 0, (1000 and 0xFF).toByte(), ((1000 shr 8) and 0xFF).toByte(),
            (400 and 0xFF).toByte(), ((400 shr 8) and 0xFF).toByte(), 1, 0, 2, 0, 3, 0, 4, 0, 16
        )
        assertArrayEquals(expectedPayload, plain.copyOfRange(2, 18))
        // 帧头与 CRC 保持明文不变
        assertEquals(frame[0], plain[0])
        assertEquals(frame[1], plain[1])
        assertEquals(frame[18], plain[18])
        assertEquals(frame[19], plain[19])
    }

    @Test
    fun tokenKeyDerivation() {
        val key = Protocol.buildTokenKey(123456, byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte()))
        assertArrayEquals(tokenKey, key)
    }

    @Test
    fun manufacturerDataExtraction() {
        // AD: [len=5][type=0xFF][company=0x34,0x12][AA,BB] + [len=2][type=0x01][0x06]
        val scan = byteArrayOf(5, 0xFF.toByte(), 0x34, 0x12, 0xAA.toByte(), 0xBB.toByte(), 2, 0x01, 0x06)
        assertArrayEquals(byteArrayOf(0x34, 0x12, 0xAA.toByte(), 0xBB.toByte()), Protocol.extractManufacturerData(scan))
    }
}
