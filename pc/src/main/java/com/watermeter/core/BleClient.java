package com.watermeter.core;

import org.simplejavable.BluetoothUUID;
import org.simplejavable.Characteristic;
import org.simplejavable.Peripheral;
import org.simplejavable.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 单个 BLE 连接的封装：连接、发现 FFF0/FFF1、开启通知、串行写队列、断开释放。
 *
 * <p>SimpleBLE 的异步回调在它的回调线程中触发，Swing 调用方需自行
 * 使用 {@code SwingUtilities.invokeLater} 切回界面线程。</p>
 */
public final class BleClient {

    public interface Listener {
        void onReady();

        void onNotify(byte[] data);

        void onDisconnected();

        void onError(String message);
    }

    private static final BluetoothUUID SERVICE_UUID = new BluetoothUUID(Protocol.SERVICE_UUID);
    private static final BluetoothUUID CHARACTERISTIC_UUID = new BluetoothUUID(Protocol.CHAR_UUID);

    private final Listener listener;
    private final Object writeLock = new Object();
    private final Deque<byte[]> queue = new ArrayDeque<>();
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "water-meter-ble-io");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Peripheral peripheral;
    private volatile boolean closed = true;
    private volatile boolean ready;
    private volatile boolean useWriteRequest = true;
    private boolean writing;

    public BleClient(Listener listener) {
        this.listener = listener;
    }

    public boolean isReady() {
        return ready && !closed;
    }

    public boolean isConnected() {
        Peripheral current = peripheral;
        if (current == null || closed) {
            return false;
        }
        try {
            return current.isConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    public void connect(DeviceItem item) {
        if (item == null || item.peripheral() == null) {
            listener.onError("没有可连接的 BLE 设备");
            return;
        }
        closed = false;
        ready = false;
        synchronized (writeLock) {
            queue.clear();
            writing = false;
        }
        Peripheral current = item.peripheral();
        peripheral = current;
        current.setEventListener(new Peripheral.EventListener() {
            @Override
            public void onDisconnected() {
                handleRemoteDisconnected(current);
            }
        });
        try {
            current.connectAsync().whenComplete((ignored, error) -> {
                if (closed) {
                    return;
                }
                if (error != null) {
                    failAndClose("连接失败：" + rootMessage(error), true);
                    return;
                }
                setUpGatt(current);
            });
        } catch (Throwable t) {
            failAndClose("连接失败：" + rootMessage(t), false);
        }
    }

    private void setUpGatt(Peripheral current) {
        try {
            List<Service> services = current.services();
            Service targetService = null;
            for (Service service : services) {
                if (Protocol.SERVICE_UUID.equalsIgnoreCase(service.uuid())) {
                    targetService = service;
                    break;
                }
            }
            if (targetService == null) {
                failAndClose("未找到 FFF0 服务", true);
                return;
            }
            Characteristic targetCharacteristic = null;
            for (Characteristic characteristic : targetService.characteristics()) {
                if (Protocol.CHAR_UUID.equalsIgnoreCase(characteristic.uuid())) {
                    targetCharacteristic = characteristic;
                    break;
                }
            }
            if (targetCharacteristic == null) {
                failAndClose("未找到 FFF1 特征", true);
                return;
            }
            if (targetCharacteristic.canWriteRequest()) {
                useWriteRequest = true;
            } else if (targetCharacteristic.canWriteCommand()) {
                useWriteRequest = false;
            } else {
                failAndClose("FFF1 特征不支持写入", true);
                return;
            }

            Peripheral.DataCallback callback = data -> {
                if (!closed && data != null) {
                    listener.onNotify(data);
                }
            };
            CompletableFuture<Void> subscription;
            if (targetCharacteristic.canNotify()) {
                subscription = current.notifyAsync(SERVICE_UUID, CHARACTERISTIC_UUID, callback);
            } else if (targetCharacteristic.canIndicate()) {
                subscription = current.indicateAsync(SERVICE_UUID, CHARACTERISTIC_UUID, callback);
            } else {
                failAndClose("FFF1 特征不支持通知", true);
                return;
            }
            subscription.whenComplete((ignored, error) -> {
                if (closed) {
                    return;
                }
                if (error != null) {
                    failAndClose("开启通知失败：" + rootMessage(error), true);
                    return;
                }
                ready = true;
                listener.onReady();
            });
        } catch (Throwable t) {
            failAndClose("发现服务失败：" + rootMessage(t), true);
        }
    }

    private void handleRemoteDisconnected(Peripheral source) {
        if (closed || source != peripheral) {
            return;
        }
        closed = true;
        ready = false;
        synchronized (writeLock) {
            queue.clear();
            writing = false;
        }
        listener.onDisconnected();
    }

    /** 追加一帧到写队列，串行发送。 */
    public void write(byte[] data) {
        if (data == null) {
            return;
        }
        synchronized (writeLock) {
            if (closed) {
                return;
            }
            queue.addLast(data);
        }
        drainWriteQueue();
    }

    private void drainWriteQueue() {
        byte[] frame;
        Peripheral current;
        synchronized (writeLock) {
            if (writing || closed) {
                return;
            }
            frame = queue.pollFirst();
            if (frame == null) {
                return;
            }
            writing = true;
            current = peripheral;
        }
        if (current == null) {
            writeFinished();
            failAndClose("连接已释放", false);
            return;
        }
        CompletableFuture<Void> future;
        try {
            future = useWriteRequest
                    ? current.writeRequestAsync(SERVICE_UUID, CHARACTERISTIC_UUID, frame)
                    : current.writeCommandAsync(SERVICE_UUID, CHARACTERISTIC_UUID, frame);
        } catch (Throwable t) {
            writeFinished();
            failAndClose("写入失败：" + rootMessage(t), true);
            return;
        }
        future.orTimeout(5, TimeUnit.SECONDS).whenComplete((ignored, error) -> {
            writeFinished();
            if (error != null) {
                failAndClose("写入失败：" + rootMessage(error), true);
                return;
            }
            drainWriteQueue();
        });
    }

    private void writeFinished() {
        synchronized (writeLock) {
            writing = false;
        }
    }

    private void failAndClose(String message, boolean disconnect) {
        if (closed) {
            return;
        }
        closed = true;
        ready = false;
        synchronized (writeLock) {
            queue.clear();
            writing = false;
        }
        listener.onError(message);
        if (disconnect) {
            Peripheral current = peripheral;
            if (current != null) {
                ioExecutor.execute(() -> {
                    try {
                        current.disconnect();
                    } catch (Throwable ignored) {
                        // 连接本身已经异常，释放失败无需再次提示
                    }
                });
            }
        }
    }

    public void disconnect() {
        if (closed) {
            return;
        }
        closed = true;
        ready = false;
        synchronized (writeLock) {
            queue.clear();
            writing = false;
        }
        Peripheral current = peripheral;
        if (current != null) {
            ioExecutor.execute(() -> {
                try {
                    if (current.isConnected()) {
                        current.unsubscribe(SERVICE_UUID, CHARACTERISTIC_UUID);
                    }
                } catch (Throwable ignored) {
                    // 有些平台/固件在断开时取消订阅会报错，忽略即可
                }
                try {
                    current.disconnect();
                } catch (Throwable ignored) {
                    // 释放连接失败不阻塞界面关闭
                }
            });
        }
    }

    public void shutdown() {
        disconnect();
        // 让已经排队的断开任务执行完，再关闭线程；线程本身是 daemon，不会阻止进程退出
        ioExecutor.shutdown();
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
