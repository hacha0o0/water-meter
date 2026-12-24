package com.watermeter.core;

import org.simplejavable.Adapter;
import org.simplejavable.Peripheral;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PC 端 BLE 扫描封装（SimpleJavaBLE / Windows WinRT 后端）。
 * 回调在 SimpleBLE 的线程中触发，Swing 调用方需要切回 EDT。
 */
public final class BleScanner {

    public interface Listener {
        void onDeviceFound(DeviceItem item);

        void onScanStarted();

        void onScanStopped();

        void onError(String message);
    }

    private final Listener listener;
    private final Object lock = new Object();
    private final Map<String, DeviceItem> found = new LinkedHashMap<>();
    private Adapter adapter;
    private boolean scanning;

    private final Adapter.EventListener adapterListener = new Adapter.EventListener() {
        @Override
        public void onScanFound(Peripheral peripheral) {
            handlePeripheral(peripheral);
        }

        @Override
        public void onScanUpdated(Peripheral peripheral) {
            handlePeripheral(peripheral);
        }
    };

    public BleScanner(Listener listener) {
        this.listener = listener;
    }

    public boolean isScanning() {
        synchronized (lock) {
            return scanning;
        }
    }

    public List<DeviceItem> snapshot() {
        synchronized (lock) {
            return new ArrayList<>(found.values());
        }
    }

    public void start() {
        boolean started = false;
        String error = null;
        synchronized (lock) {
            if (scanning) {
                return;
            }
            found.clear();
            try {
                List<Adapter> adapters = Adapter.getAdapters();
                if (adapters.isEmpty()) {
                    error = "未检测到蓝牙适配器";
                } else {
                    Adapter selected = adapters.get(0);
                    for (Adapter candidate : adapters) {
                        if (candidate.isPowered()) {
                            selected = candidate;
                            break;
                        }
                    }
                    if (!selected.isPowered()) {
                        error = "蓝牙未开启或不可用";
                    } else {
                        adapter = selected;
                        adapter.setEventListener(adapterListener);
                        scanning = true;
                        adapter.scanStart();
                        started = true;
                    }
                }
            } catch (Throwable t) {
                scanning = false;
                error = "无法启动蓝牙扫描：" + rootMessage(t);
            }
        }
        if (error != null) {
            listener.onError(error);
        } else if (started) {
            listener.onScanStarted();
        }
    }

    public void stop() {
        boolean wasScanning;
        Adapter current;
        synchronized (lock) {
            wasScanning = scanning;
            scanning = false;
            current = adapter;
        }
        if (current != null) {
            try {
                current.scanStop();
            } catch (Throwable ignored) {
                // 适配器可能已经被系统移除，这里不再向界面抛错
            }
        }
        if (wasScanning) {
            listener.onScanStopped();
        }
    }

    public void close() {
        stop();
    }

    private void handlePeripheral(Peripheral peripheral) {
        if (peripheral == null) {
            return;
        }
        synchronized (lock) {
            if (!scanning) {
                return;
            }
        }
        try {
            String name = safe(() -> peripheral.getIdentifier(), "");
            String address = safe(() -> peripheral.getAddress().toString(), "");
            if (address.isBlank()) {
                return;
            }
            int rssi;
            try {
                rssi = peripheral.getRssi();
            } catch (Throwable t) {
                rssi = 0;
            }
            DeviceItem item = new DeviceItem(
                    address,
                    name,
                    rssi,
                    parseDeviceNumber(name),
                    buildScanRecord(peripheral),
                    peripheral
            );
            synchronized (lock) {
                if (!scanning) {
                    return;
                }
                found.put(address, item);
            }
            listener.onDeviceFound(item);
        } catch (Throwable t) {
            // 个别设备可能在扫描结果里已经消失，忽略这一次更新
        }
    }

    /**
     * WinRT 后端不直接提供原始广播记录，这里根据 SimpleBLE 的厂商数据
     * 重新拼出 Android 风格的 AD 结构：[len][0xFF][companyId LE][payload]。
     */
    private static byte[] buildScanRecord(Peripheral peripheral) {
        try {
            Map<Integer, byte[]> manufacturerData = peripheral.manufacturerData();
            if (manufacturerData == null || manufacturerData.isEmpty()) {
                return new byte[0];
            }
            Map.Entry<Integer, byte[]> entry = manufacturerData.entrySet().iterator().next();
            int companyId = entry.getKey() == null ? 0 : entry.getKey();
            byte[] payload = entry.getValue() == null ? new byte[0] : entry.getValue();
            byte[] record = new byte[4 + payload.length];
            record[0] = (byte) (3 + payload.length);
            record[1] = (byte) 0xFF;
            record[2] = (byte) (companyId & 0xFF);
            record[3] = (byte) ((companyId >>> 8) & 0xFF);
            System.arraycopy(payload, 0, record, 4, payload.length);
            return record;
        } catch (Throwable t) {
            return new byte[0];
        }
    }

    private static Integer parseDeviceNumber(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            }
        }
        if (digits.length() == 0) {
            return null;
        }
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String safe(SupplierWithException supplier, String fallback) {
        try {
            String value = supplier.get();
            return value == null ? fallback : value;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private interface SupplierWithException {
        String get() throws Exception;
    }

    private static String rootMessage(Throwable t) {
        Throwable current = t;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank()
                ? current.getClass().getSimpleName()
                : message;
    }
}
