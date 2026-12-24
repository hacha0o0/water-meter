package com.watermeter.core;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 水控表 BLE 协议（PC 端 Java 版）。
 *
 * <p>帧结构（20 字节）：[0]=0x03 [1]=命令字 [2..17]=16 字节载荷
 * [18..19]=CRC16-XMODEM（小端，明文）。除握手命令（0x0F）用 tokenKey
 * 加密外，其余命令都用会话 key 加密；加密只作用于 [2..17]。</p>
 */
public final class Protocol {

    private Protocol() {
    }

    public static final String SERVICE_UUID = "0000fff0-0000-1000-8000-00805f9b34fb";
    public static final String CHAR_UUID = "0000fff1-0000-1000-8000-00805f9b34fb";
    public static final String CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb";

    /** 固定前缀 "ZSKJ-SKJ"。 */
    private static final byte[] PREFIX = {
            0x5A, 0x53, 0x4B, 0x4A, 0x2D, 0x53, 0x4B, 0x4A
    };

    private static final SecureRandom RANDOM = new SecureRandom();

    public static final int CMD_UNIT_PRICE = 0x01;
    public static final int CMD_USER_DATA = 0x02;
    public static final int CMD_END_USE = 0x03;
    public static final int CMD_ON_OFF = 0x04;
    public static final int CMD_HISTORY = 0x06;
    public static final int CMD_TOKEN = 0x0F;
    public static final int CMD_OVER_USER_DATA = 0x87;

    public static final Map<Integer, String> ERROR_MESSAGES;

    static {
        Map<Integer, String> messages = new LinkedHashMap<>();
        messages.put(1, "数据头错误");
        messages.put(2, "数据长度错误");
        messages.put(3, "机器编号错误");
        messages.put(4, "数据校验CRC错误");
        messages.put(9, "数据结尾错误");
        messages.put(12, "不允许升级");
        messages.put(13, "设备正常在升级中");
        messages.put(14, "硬件版本错误");
        messages.put(15, "升级数据长度错误");
        messages.put(16, "升级数据CRC错误");
        messages.put(17, "升级数据包编号错误");
        messages.put(18, "升级文件总CRC错误");
        messages.put(19, "升级文件软件版本错误");
        messages.put(20, "秘钥过期");
        messages.put(21, "设备使用中");
        messages.put(22, "用户ID错误");
        messages.put(23, "服务ID错误");
        messages.put(26, "余额不足");
        messages.put(27, "消费数据错误");
        messages.put(98, "设备未注册");
        messages.put(99, "未知错误，无法识别的命令");
        ERROR_MESSAGES = Collections.unmodifiableMap(messages);
    }

    /** CRC16-XMODEM，结果按小端追加到帧尾。 */
    public static int crc16Xmodem(byte[] data, int length) {
        int crc = 0;
        for (int i = 0; i < length; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) : (crc << 1);
                crc &= 0xFFFF;
            }
        }
        return crc & 0xFFFF;
    }

    public static int crc16Xmodem(byte[] data) {
        return crc16Xmodem(data, data.length);
    }

    private static byte[] aes(boolean encrypt, byte[] block, byte[] key) {
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key, "AES"));
            return cipher.doFinal(block);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES 运算失败", e);
        }
    }

    /** 会话 key = "ZSKJ-SKJ" + 8 字节随机数（每字节 0~99）。 */
    public static byte[] newSessionKey() {
        byte[] key = new byte[16];
        System.arraycopy(PREFIX, 0, key, 0, 8);
        for (int i = 8; i < 16; i++) {
            key[i] = (byte) RANDOM.nextInt(100);
        }
        return key;
    }

    /** 握手 key = "ZSKJ-SKJ" + 设备编号(小端 4 字节) + 广播数据前 4 字节。 */
    public static byte[] buildTokenKey(int deviceNumber, byte[] advertisData) {
        byte[] key = new byte[16];
        System.arraycopy(PREFIX, 0, key, 0, 8);
        key[8] = (byte) (deviceNumber & 0xFF);
        key[9] = (byte) ((deviceNumber >>> 8) & 0xFF);
        key[10] = (byte) ((deviceNumber >>> 16) & 0xFF);
        key[11] = (byte) ((deviceNumber >>> 24) & 0xFF);
        for (int i = 0; i < 4; i++) {
            key[12 + i] = i < advertisData.length ? advertisData[i] : 0;
        }
        return key;
    }

    private static byte[] frame(int cmd, byte[] payload, byte[] key) {
        if (payload.length != 16) {
            throw new IllegalArgumentException("payload must be 16 bytes");
        }
        byte[] frame = new byte[20];
        frame[0] = 0x03;
        frame[1] = (byte) cmd;
        System.arraycopy(payload, 0, frame, 2, 16);
        int crc = crc16Xmodem(frame, 18);
        frame[18] = (byte) (crc & 0xFF);
        frame[19] = (byte) ((crc >>> 8) & 0xFF);
        byte[] encrypted = aes(true, java.util.Arrays.copyOfRange(frame, 2, 18), key);
        System.arraycopy(encrypted, 0, frame, 2, 16);
        return frame;
    }

    /**
     * 握手：载荷 = 会话 key 后 8 字节 + 0,0 + 年月日时分秒（BCD 编码）。
     */
    public static byte[] buildToken(byte[] sessionKey, byte[] tokenKey, Calendar calendar) {
        byte[] payload = new byte[16];
        System.arraycopy(sessionKey, 8, payload, 0, 8);
        payload[8] = 0;
        payload[9] = 0;
        payload[10] = bcd(calendar.get(Calendar.YEAR) % 100);
        payload[11] = bcd(calendar.get(Calendar.MONTH) + 1);
        payload[12] = bcd(calendar.get(Calendar.DAY_OF_MONTH));
        payload[13] = bcd(calendar.get(Calendar.HOUR_OF_DAY));
        payload[14] = bcd(calendar.get(Calendar.MINUTE));
        payload[15] = bcd(calendar.get(Calendar.SECOND));
        return frame(CMD_TOKEN, payload, tokenKey);
    }

    private static byte bcd(int value) {
        return (byte) (((value / 10) << 4) | (value % 10));
    }

    /** 0x01 单价/阶梯/脉冲/工作模式/超时。 */
    public static byte[] buildUnitPrice(
            int workMode, int pulses, int waterVolume, int unitPrice,
            int ladderPrice0, int ladderPrice1, int ladderWater0, int ladderWater1,
            int outTime, byte[] sessionKey) {
        byte[] payload = new byte[16];
        payload[0] = (byte) workMode;
        payload[1] = (byte) (pulses & 0xFF);
        payload[2] = (byte) ((pulses >>> 8) & 0xFF);
        payload[3] = (byte) (waterVolume & 0xFF);
        payload[4] = (byte) ((waterVolume >>> 8) & 0xFF);
        payload[5] = (byte) (unitPrice & 0xFF);
        payload[6] = (byte) ((unitPrice >>> 8) & 0xFF);
        payload[7] = (byte) (ladderPrice0 & 0xFF);
        payload[8] = (byte) ((ladderPrice0 >>> 8) & 0xFF);
        payload[9] = (byte) (ladderPrice1 & 0xFF);
        payload[10] = (byte) ((ladderPrice1 >>> 8) & 0xFF);
        payload[11] = (byte) (ladderWater0 & 0xFF);
        payload[12] = (byte) ((ladderWater0 >>> 8) & 0xFF);
        payload[13] = (byte) (ladderWater1 & 0xFF);
        payload[14] = (byte) ((ladderWater1 >>> 8) & 0xFF);
        payload[15] = (byte) outTime;
        return frame(CMD_UNIT_PRICE, payload, sessionKey);
    }

    /**
     * 0x02 用户数据：设备编号(4) + 用户ID(4) + 余额低16位(2) +
     * 预消费低16位(2) + 余额高16位(2) + 0,0。
     */
    public static byte[] buildUserData(
            int deviceNumber, int userId, int balance, int prepay, byte[] key) {
        byte[] payload = new byte[16];
        putLe32(payload, 0, deviceNumber);
        putLe32(payload, 4, userId);
        payload[8] = (byte) (balance & 0xFF);
        payload[9] = (byte) ((balance >>> 8) & 0xFF);
        payload[10] = (byte) (prepay & 0xFF);
        payload[11] = (byte) ((prepay >>> 8) & 0xFF);
        payload[12] = (byte) ((balance >>> 16) & 0xFF);
        payload[13] = (byte) ((balance >>> 24) & 0xFF);
        return frame(CMD_USER_DATA, payload, key);
    }

    /** 0x04 开阀(1)/关阀(0)。 */
    public static byte[] buildOnOff(int deviceNumber, int userId, int on, byte[] key) {
        byte[] payload = new byte[16];
        putLe32(payload, 0, deviceNumber);
        putLe32(payload, 4, userId);
        payload[8] = (byte) on;
        return frame(CMD_ON_OFF, payload, key);
    }

    /** 0x03 结束用水。 */
    public static byte[] buildEndUse(int deviceNumber, int userId, byte[] key) {
        byte[] payload = new byte[16];
        putLe32(payload, 0, deviceNumber);
        putLe32(payload, 4, userId);
        payload[8] = 1;
        return frame(CMD_END_USE, payload, key);
    }

    /** 0x06 查询历史消费记录。 */
    public static byte[] buildHistory(int deviceNumber, int userId, byte[] key) {
        byte[] payload = new byte[16];
        putLe32(payload, 0, deviceNumber);
        putLe32(payload, 4, userId);
        return frame(CMD_HISTORY, payload, key);
    }

    /** 0x87 应答设备 0x07 请求。 */
    public static byte[] buildOverUserData(byte[] key) {
        return frame(CMD_OVER_USER_DATA, new byte[16], key);
    }

    /** 解密收到的 20 字节响应（只解 [2..17]），返回 20 字节明文帧。 */
    public static byte[] decryptFrame(byte[] frame, byte[] key) {
        if (frame.length < 20) {
            return frame;
        }
        byte[] out = java.util.Arrays.copyOf(frame, 20);
        byte[] decrypted = aes(false, java.util.Arrays.copyOfRange(frame, 2, 18), key);
        System.arraycopy(decrypted, 0, out, 2, 16);
        return out;
    }

    private static void putLe32(byte[] buffer, int offset, int value) {
        buffer[offset] = (byte) (value & 0xFF);
        buffer[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        buffer[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        buffer[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    /** 从扫描原始广播字节里取出 AD 类型 0xFF（厂商自定义数据，含 2 字节厂商 ID）。 */
    public static byte[] extractManufacturerData(byte[] scanRecord) {
        int i = 0;
        while (i < scanRecord.length) {
            int len = scanRecord[i] & 0xFF;
            if (len == 0) {
                break;
            }
            if (i + len >= scanRecord.length) {
                break;
            }
            int type = scanRecord[i + 1] & 0xFF;
            if (type == 0xFF) {
                return java.util.Arrays.copyOfRange(scanRecord, i + 2, i + 1 + len);
            }
            i += 1 + len;
        }
        return new byte[0];
    }

    /**
     * 按设置取“广播数据前 4 字节”的来源：
     * 0 = 厂商数据（含 2 字节厂商 ID，默认）
     * 1 = 厂商数据去掉 2 字节厂商 ID
     * 2 = 原始广播数据前 4 字节
     */
    public static byte[] advertisDataForToken(byte[] scanRecord, int mode) {
        if (mode == 1) {
            byte[] manufacturer = extractManufacturerData(scanRecord);
            return manufacturer.length > 2
                    ? java.util.Arrays.copyOfRange(manufacturer, 2, manufacturer.length)
                    : new byte[0];
        }
        if (mode == 2) {
            return scanRecord.length >= 4
                    ? java.util.Arrays.copyOfRange(scanRecord, 0, 4)
                    : scanRecord;
        }
        return extractManufacturerData(scanRecord);
    }
}
