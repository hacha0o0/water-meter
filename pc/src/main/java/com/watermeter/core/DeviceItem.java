package com.watermeter.core;

import org.simplejavable.Peripheral;

/**
 * 扫描到的一台 BLE 设备。
 *
 * <p>{@code peripheral} 保留 SimpleJavaBLE 的原生对象句柄，用于后续连接；
 * {@code rawScan} 按 Android 广播记录（AD 结构）格式保存厂商数据，
 * 方便沿用原协议里提取广播字节的逻辑。</p>
 */
public record DeviceItem(
        String address,
        String name,
        int rssi,
        Integer deviceNumber,
        byte[] rawScan,
        Peripheral peripheral
) {

    public String displayName() {
        return name == null || name.isBlank() ? "（未命名）" : name;
    }
}
