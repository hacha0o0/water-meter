package com.watermeter.core;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Calendar;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

/**
 * 协议参考向量由反编译的小程序 JS 逻辑逐字节对照得到：
 * - TOKEN 030FFB2B231C7ACC3E765D964AD0D2D3E0742178
 * - UNIT  03013CC2D7A1B156180BB5641533FC54881EC7AE
 * - USER  030237C10AAB52BBA3EF08DD617D2BB9AB002B24
 */
public class ProtocolTest {

    private final byte[] session = concat("ZSKJ-SKJ".getBytes(StandardCharsets.UTF_8),
            new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
    private final byte[] tokenKey = concat(
            "ZSKJ-SKJ".getBytes(StandardCharsets.UTF_8),
            new byte[]{0x40, (byte) 0xE2, 0x01, 0x00},
            new byte[]{(byte) 0xAA, (byte) 0xBB, (byte) 0xCC, (byte) 0xDD}
    );

    @Test
    public void crc16XmodemMatchesJs() {
        byte[] data = Hex.hexToBytes("030F0A141E28323C465000001A0C0F141E2D");
        assertEquals(0xA694, Protocol.crc16Xmodem(data, 18));
    }

    @Test
    public void tokenFrameMatchesJs() {
        Calendar calendar = Calendar.getInstance();
        calendar.set(2026, Calendar.DECEMBER, 15, 21, 45, 30);
        calendar.set(Calendar.MILLISECOND, 0);
        byte[] frame = Protocol.buildToken(session, tokenKey, calendar);
        assertEquals("030FFB2B231C7ACC3E765D964AD0D2D3E0742178", Hex.toHex(frame));
    }

    @Test
    public void unitPriceFrameMatchesJs() {
        byte[] frame = Protocol.buildUnitPrice(32, 100, 1000, 400, 1, 2, 3, 4, 16, session);
        assertEquals("03013CC2D7A1B156180BB5641533FC54881EC7AE", Hex.toHex(frame));
    }

    @Test
    public void userDataFrameMatchesJs() {
        byte[] frame = Protocol.buildUserData(123456, 99, 100, 1000, session);
        assertEquals("030237C10AAB52BBA3EF08DD617D2BB9AB002B24", Hex.toHex(frame));
    }

    @Test
    public void decryptFrameRestoresPlainPayload() {
        byte[] frame = Protocol.buildUnitPrice(32, 100, 1000, 400, 1, 2, 3, 4, 16, session);
        byte[] plain = Protocol.decryptFrame(frame, session);
        assertEquals(0x03, plain[0] & 0xFF);
        assertEquals(0x01, plain[1] & 0xFF);
        byte[] expectedPayload = new byte[]{
                32, 100, 0, (byte) (1000 & 0xFF), (byte) ((1000 >> 8) & 0xFF),
                (byte) (400 & 0xFF), (byte) ((400 >> 8) & 0xFF), 1, 0, 2, 0, 3, 0, 4, 0, 16
        };
        assertArrayEquals(expectedPayload, java.util.Arrays.copyOfRange(plain, 2, 18));
        assertEquals(frame[0], plain[0]);
        assertEquals(frame[1], plain[1]);
        assertEquals(frame[18], plain[18]);
        assertEquals(frame[19], plain[19]);
    }

    @Test
    public void tokenKeyDerivation() {
        byte[] key = Protocol.buildTokenKey(123456,
                new byte[]{(byte) 0xAA, (byte) 0xBB, (byte) 0xCC, (byte) 0xDD});
        assertArrayEquals(tokenKey, key);
    }

    @Test
    public void manufacturerDataExtraction() {
        byte[] scan = new byte[]{
                5, (byte) 0xFF, 0x34, 0x12, (byte) 0xAA, (byte) 0xBB,
                2, 0x01, 0x06
        };
        assertArrayEquals(
                new byte[]{0x34, 0x12, (byte) 0xAA, (byte) 0xBB},
                Protocol.extractManufacturerData(scan)
        );
    }

    private static byte[] concat(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) {
            length += part.length;
        }
        byte[] result = new byte[length];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, result, offset, part.length);
            offset += part.length;
        }
        return result;
    }
}
