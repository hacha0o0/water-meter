package com.watermeter.ui;

import com.watermeter.core.BleClient;
import com.watermeter.core.DeviceItem;
import com.watermeter.core.Hex;
import com.watermeter.core.Prefs;
import com.watermeter.core.Protocol;
import com.watermeter.core.WaterParams;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.ByteArrayOutputStream;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Locale;

/**
 * PC 端控制窗口：对应 Android 版 ControlActivity。
 * 负责握手、设置单价/用户数据、开关阀、结束用水、查询历史及日志显示。
 */
public final class ControlFrame extends JFrame {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int TIMEOUT_MILLIS = 8000;

    private final JLabel statusLabel = new JLabel("正在连接…");
    private final JTextArea deviceText = new JTextArea();
    private final JLabel usageLabel = new JLabel(" ");
    private final JTextArea logArea = new JTextArea();
    private final JButton btnOpen = new JButton("开阀");
    private final JButton btnClose = new JButton("关阀");
    private final JButton btnEnd = new JButton("结束用水");
    private final JButton btnHistory = new JButton("查询历史");
    private final JButton btnRehandshake = new JButton("重新握手");
    private final JButton btnDisconnect = new JButton("断开");

    private final BleClient ble;
    private final WaterParams params;
    private final byte[] sessionKey;
    private final byte[] tokenKey;
    private final int deviceNumber;
    private final String address;
    private final String deviceName;
    private final byte[] rawScan;

    private final ByteArrayOutputStream rxBuffer = new ByteArrayOutputStream();
    private final StringBuilder logBuffer = new StringBuilder();
    private final Timer timeoutTimer;
    private final Timer handshakeTimer;

    private boolean connected;
    private boolean ready;
    private boolean valveOpen;
    private int expected = -1;
    private boolean closing;
    private boolean disposed;

    public ControlFrame(DeviceItem item, int deviceNumber) {
        super(item.name() == null || item.name().isBlank() ? "连接水表" : item.name());
        this.deviceNumber = deviceNumber;
        this.address = item.address() == null ? "" : item.address();
        this.deviceName = item.name() == null ? "" : item.name();
        this.rawScan = item.rawScan() == null ? new byte[0] : item.rawScan();
        this.params = Prefs.load();
        this.sessionKey = Protocol.newSessionKey();
        this.tokenKey = Protocol.buildTokenKey(
                deviceNumber,
                Protocol.advertisDataForToken(rawScan, params.advMode())
        );

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(660, 560));
        setSize(820, 720);
        setLocationRelativeTo(null);

        timeoutTimer = new Timer(TIMEOUT_MILLIS, event -> handleTimeout());
        timeoutTimer.setRepeats(false);
        handshakeTimer = new Timer(1000, event -> {
            if (!disposed && connected) {
                sendToken();
            } else {
                timeoutTimer.stop();
            }
        });
        handshakeTimer.setRepeats(false);

        buildUi();
        bindEvents();

        ble = new BleClient(new BleClient.Listener() {
            @Override
            public void onReady() {
                dispatch(() -> handleReady());
            }

            @Override
            public void onNotify(byte[] data) {
                dispatch(() -> handleRaw(data));
            }

            @Override
            public void onDisconnected() {
                dispatch(ControlFrame.this::handleDisconnected);
            }

            @Override
            public void onError(String message) {
                dispatch(() -> {
                    connected = false;
                    ready = false;
                    timeoutTimer.stop();
                    handshakeTimer.stop();
                    setButtons();
                    log("错误：" + message);
                    statusLabel.setText(message);
                });
            }
        });

        setButtons();
        statusLabel.setText("正在连接…");
        log("开始连接 " + address);
        ble.connect(item);
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD, 15f));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(statusLabel);
        top.add(Box.createVerticalStrut(4));

        deviceText.setEditable(false);
        deviceText.setLineWrap(true);
        deviceText.setWrapStyleWord(false);
        deviceText.setOpaque(false);
        deviceText.setFont(deviceText.getFont().deriveFont(12f));
        deviceText.setText("设备：" + deviceName + "\n地址：" + address + "\n编号：" + deviceNumber
                + "\n广播：" + Hex.toHex(rawScan));
        deviceText.setMaximumSize(new Dimension(Integer.MAX_VALUE, 70));
        deviceText.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(deviceText);
        top.add(Box.createVerticalStrut(8));

        top.add(buttonRow(btnOpen, btnClose));
        top.add(Box.createVerticalStrut(6));
        top.add(buttonRow(btnEnd, btnHistory));
        top.add(Box.createVerticalStrut(6));
        top.add(buttonRow(btnRehandshake, btnDisconnect));
        top.add(Box.createVerticalStrut(6));

        usageLabel.setFont(usageLabel.getFont().deriveFont(13f));
        usageLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(usageLabel);
        top.add(Box.createVerticalStrut(4));

        JLabel logTitle = new JLabel("日志");
        logTitle.setForeground(new Color(0x66, 0x66, 0x66));
        logTitle.setFont(logTitle.getFont().deriveFont(12f));
        logTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(logTitle);

        root.add(top, BorderLayout.NORTH);

        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(false);
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createLineBorder(new Color(0xD0, 0xD0, 0xD0)));
        root.add(logScroll, BorderLayout.CENTER);

        setContentPane(root);
    }

    private JPanel buttonRow(JButton left, JButton right) {
        JPanel row = new JPanel(new GridLayout(1, 2, 8, 0));
        row.add(left);
        row.add(right);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        return row;
    }

    private void bindEvents() {
        btnOpen.addActionListener(event -> {
            if (ready) {
                sendOnOff(1);
            } else {
                showHint("尚未完成握手");
            }
        });
        btnClose.addActionListener(event -> {
            if (ready) {
                sendOnOff(0);
            } else {
                showHint("尚未完成握手");
            }
        });
        btnEnd.addActionListener(event -> {
            if (ready) {
                sendEndUse();
            } else {
                showHint("尚未完成握手");
            }
        });
        btnHistory.addActionListener(event -> {
            if (connected && ready) {
                sendHistory();
            } else {
                showHint("尚未就绪");
            }
        });
        btnRehandshake.addActionListener(event -> {
            if (connected) {
                sendToken();
            } else {
                showHint("尚未连接");
            }
        });
        btnDisconnect.addActionListener(event -> disconnectAndClose());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                disconnectAndClose();
            }
        });
    }

    private void dispatch(Runnable runnable) {
        SwingUtilities.invokeLater(() -> {
            if (!disposed) {
                runnable.run();
            }
        });
    }

    private void handleReady() {
        if (disposed) {
            return;
        }
        connected = true;
        Prefs.setLastDeviceNumber(deviceNumber);
        setButtons();
        log("服务就绪，1 秒后发送握手");
        handshakeTimer.stop();
        handshakeTimer.start();
    }

    private void handleDisconnected() {
        if (disposed) {
            return;
        }
        connected = false;
        ready = false;
        timeoutTimer.stop();
        handshakeTimer.stop();
        setButtons();
        statusLabel.setText("蓝牙已断开");
        log("蓝牙已断开");
    }

    private void handleTimeout() {
        if (expected != -1) {
            int command = expected;
            expected = -1;
            log(String.format(Locale.ROOT, "等待 0x%02X 响应超时", command));
            statusLabel.setText("等待响应超时");
        }
    }

    private void setButtons() {
        btnOpen.setEnabled(ready);
        btnClose.setEnabled(ready);
        btnEnd.setEnabled(ready);
        btnHistory.setEnabled(ready && connected);
        btnRehandshake.setEnabled(connected);
        btnDisconnect.setEnabled(!disposed);
    }

    private void send(byte[] frame, String label) {
        log("TX[" + label + "] " + Hex.toHex(frame));
        ble.write(frame);
    }

    private void expect(int command) {
        expected = command;
        timeoutTimer.restart();
    }

    private void sendToken() {
        if (!connected) {
            return;
        }
        send(Protocol.buildToken(sessionKey, tokenKey, Calendar.getInstance()), "握手");
        expect(0x8F);
    }

    private void sendHistory() {
        send(Protocol.buildHistory(deviceNumber, params.userId(), sessionKey), "历史");
        expect(0x86);
    }

    private void sendUnitPrice() {
        send(
                Protocol.buildUnitPrice(
                        params.workMode(), params.pulses(), params.waterVolume(), params.unitPrice(),
                        params.ladderPrice0(), params.ladderPrice1(),
                        params.ladderWater0(), params.ladderWater1(),
                        params.outTime(), sessionKey),
                "单价"
        );
        expect(0x81);
    }

    private void sendUserData() {
        send(
                Protocol.buildUserData(deviceNumber, params.userId(),
                        params.balance(), params.prepay(), sessionKey),
                "用户"
        );
        expect(0x82);
    }

    private void sendOnOff(int on) {
        send(Protocol.buildOnOff(deviceNumber, params.userId(), on, sessionKey),
                on == 1 ? "开阀" : "关阀");
        expect(0x84);
    }

    private void sendEndUse() {
        send(Protocol.buildEndUse(deviceNumber, params.userId(), sessionKey), "结束用水");
        expect(0x83);
    }

    private void handleRaw(byte[] data) {
        if (data == null || data.length == 0) {
            return;
        }
        log("RX " + Hex.toHex(data));
        rxBuffer.write(data, 0, data.length);
        byte[] buffer = rxBuffer.toByteArray();
        rxBuffer.reset();
        int offset = 0;
        while (buffer.length - offset >= 20) {
            byte[] frame = Arrays.copyOfRange(buffer, offset, offset + 20);
            offset += 20;
            handleFrame(frame);
        }
        if (offset < buffer.length) {
            rxBuffer.write(buffer, offset, buffer.length - offset);
        }
    }

    private void handleFrame(byte[] encrypted) {
        byte[] response;
        try {
            response = Protocol.decryptFrame(encrypted, sessionKey);
        } catch (Exception e) {
            log("解密失败：" + e.getMessage());
            return;
        }
        if ((response[0] & 0xFF) != 0x03) {
            log("未知帧头：" + (response[0] & 0xFF));
            return;
        }
        int[] b = new int[20];
        for (int i = 0; i < 20; i++) {
            b[i] = response[i] & 0xFF;
        }
        int command = b[1];
        if (expected == command) {
            expected = -1;
            timeoutTimer.stop();
        }

        switch (command) {
            case 0x8F -> {
                if (b[2] != 0) {
                    showError(b[2]);
                    return;
                }
                log("握手成功 硬件版本 " + b[4] + "." + b[5] + " 软件版本 " + b[6] + "." + b[7]);
                if (b[8] > 0) {
                    sendHistory();
                } else {
                    sendUnitPrice();
                }
            }
            case 0x86 -> {
                int uid = le32(b, 2);
                int money = le16(b, 6);
                int pulses = le16(b, 10);
                String date = String.format(Locale.ROOT, "20%02X-%02X-%02X %02X:%02X:%02X",
                        b[12], b[13], b[14], b[15], b[16], b[17]);
                log("历史记录：用户 " + uid + "，金额 " + (money / 100.0) + " 元，脉冲 " + pulses
                        + "，时间 " + date);
                sendUnitPrice();
            }
            case 0x81 -> {
                if (b[2] == 0) {
                    log("单价设置成功");
                    sendUserData();
                } else {
                    showError(b[2]);
                }
            }
            case 0x82 -> {
                if (b[2] == 0) {
                    log("用户数据设置成功，可以开阀/关阀");
                    ready = true;
                    statusLabel.setText("已就绪");
                    setButtons();
                } else {
                    showError(b[2]);
                }
            }
            case 0x84 -> {
                if (b[2] != 0) {
                    showError(b[2]);
                } else if (b[3] == 0) {
                    valveOpen = false;
                    log("关阀成功");
                    statusLabel.setText("已就绪（阀门关闭）");
                } else {
                    valveOpen = true;
                    log("开阀成功");
                    statusLabel.setText("已就绪（阀门开启）");
                }
            }
            case 0x83 -> {
                if (b[2] != 0) {
                    showError(b[2]);
                    return;
                }
                int uid = le32(b, 7);
                int money = le16(b, 11);
                int balance = le16(b, 13);
                int pulses = le16(b, 15);
                valveOpen = false;
                double liters = params.pulses() > 0 ? (double) pulses / params.pulses() : 0.0;
                String text = "结束用水：用户 " + uid + "，消费 " + (money / 100.0) + " 元，"
                        + "余额 " + (balance / 100.0) + " 元，脉冲 " + pulses
                        + String.format(Locale.ROOT, "（%.2f 升）", liters);
                log(text);
                usageLabel.setText(text);
            }
            case 0x07 -> {
                log("设备请求结束应答（0x07），发送 0x87");
                send(Protocol.buildOverUserData(sessionKey), "应答0x87");
            }
            case 0x87 -> log("收到 0x87 应答");
            case 0xA0 -> log("收到 0xA0 应答");
            default -> log(String.format(Locale.ROOT, "收到响应 0x%02X", command));
        }
    }

    private void showError(int code) {
        String message = Protocol.ERROR_MESSAGES.getOrDefault(code, "未知错误");
        log("设备返回错误 " + code + "：" + message);
        statusLabel.setText("错误 " + code + "：" + message);
        ready = false;
        setButtons();
    }

    private static int le16(int[] b, int offset) {
        return (b[offset] & 0xFF) | ((b[offset + 1] & 0xFF) << 8);
    }

    private static int le32(int[] b, int offset) {
        return (b[offset] & 0xFF)
                | ((b[offset + 1] & 0xFF) << 8)
                | ((b[offset + 2] & 0xFF) << 16)
                | ((b[offset + 3] & 0xFF) << 24);
    }

    private void log(String line) {
        String time = LocalTime.now().format(TIME_FORMAT);
        logBuffer.append(time).append(' ').append(line).append('\n');
        if (logBuffer.length() > 20000) {
            logBuffer.delete(0, logBuffer.length() - 16000);
        }
        logArea.setText(logBuffer.toString());
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private void showHint(String message) {
        statusLabel.setText(message);
    }

    private void disconnectAndClose() {
        if (disposed || closing) {
            return;
        }
        if (valveOpen && ready && connected) {
            closing = true;
            log("阀门仍开启，先发送关阀再断开");
            statusLabel.setText("正在关阀并断开…");
            try {
                sendOnOff(0);
            } catch (RuntimeException ignored) {
                // 即使关阀帧发送失败，也继续释放连接并关闭窗口
            }
            Timer closeTimer = new Timer(800, event -> {
                ((Timer) event.getSource()).stop();
                closeNow();
            });
            closeTimer.setRepeats(false);
            closeTimer.start();
        } else {
            closeNow();
        }
    }

    private void closeNow() {
        if (disposed) {
            return;
        }
        closing = true;
        timeoutTimer.stop();
        handshakeTimer.stop();
        ble.shutdown();
        connected = false;
        ready = false;
        valveOpen = false;
        log("已断开连接");
        disposed = true;
        dispose();
    }
}
