package com.watermeter.ui;

import com.watermeter.core.BleScanner;
import com.watermeter.core.DeviceItem;
import com.watermeter.core.Prefs;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PC 端主窗口：对应 Android 版 MainActivity。
 */
public final class MainFrame extends JFrame {

    private final JLabel statusLabel = new JLabel("蓝牙未连接");
    private final JButton btnQr = new JButton("扫码连接");
    private final JButton btnManual = new JButton("手动输入编号");
    private final JButton btnScan = new JButton("开始扫描");
    private final JButton btnSettings = new JButton("参数设置");
    private final JPanel lastSection = new JPanel();
    private final JLabel lastDevice = new JLabel();
    private final JPanel topPanel = new JPanel();
    private final DefaultListModel<DeviceItem> deviceModel = new DefaultListModel<>();
    private final JList<DeviceItem> deviceList = new JList<>(deviceModel);

    private final Map<String, DeviceItem> found = new LinkedHashMap<>();
    private final BleScanner scanner;

    private boolean scanning;
    private Integer targetDeviceNumber;

    public MainFrame() {
        super("水控表");
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(620, 500));
        setSize(760, 640);
        setLocationRelativeTo(null);

        scanner = new BleScanner(new BleScanner.Listener() {
            @Override
            public void onDeviceFound(DeviceItem item) {
                SwingUtilities.invokeLater(() -> handleDeviceFound(item));
            }

            @Override
            public void onScanStarted() {
                SwingUtilities.invokeLater(MainFrame.this::scanStarted);
            }

            @Override
            public void onScanStopped() {
                // stopScan()/连接流程会主动刷新界面，避免旧的异步停止事件覆盖新的扫描状态
            }

            @Override
            public void onError(String message) {
                SwingUtilities.invokeLater(() -> {
                    scanning = false;
                    btnScan.setText("开始扫描");
                    statusLabel.setText("扫描失败：" + message);
                });
            }
        });

        buildUi();
        bindEvents();
        refreshLastDevice();
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD, 15f));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        topPanel.add(statusLabel);
        topPanel.add(Box.createVerticalStrut(8));

        JPanel row1 = new JPanel(new GridLayout(1, 2, 8, 0));
        row1.add(btnQr);
        row1.add(btnManual);
        row1.setAlignmentX(Component.LEFT_ALIGNMENT);
        row1.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        topPanel.add(row1);
        topPanel.add(Box.createVerticalStrut(6));

        JPanel row2 = new JPanel(new GridLayout(1, 2, 8, 0));
        row2.add(btnScan);
        row2.add(btnSettings);
        row2.setAlignmentX(Component.LEFT_ALIGNMENT);
        row2.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        topPanel.add(row2);
        topPanel.add(Box.createVerticalStrut(8));

        lastSection.setLayout(new BoxLayout(lastSection, BoxLayout.Y_AXIS));
        lastSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        lastSection.setOpaque(false);
        JLabel lastTitle = new JLabel("上次使用设备");
        lastTitle.setForeground(new Color(0x66, 0x66, 0x66));
        lastTitle.setFont(lastTitle.getFont().deriveFont(13f));
        lastTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        lastSection.add(lastTitle);
        lastDevice.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        lastDevice.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        lastDevice.setFont(lastDevice.getFont().deriveFont(Font.BOLD, 16f));
        lastDevice.setAlignmentX(Component.LEFT_ALIGNMENT);
        lastSection.add(lastDevice);
        lastSection.setVisible(false);
        topPanel.add(lastSection);
        topPanel.add(Box.createVerticalStrut(8));

        JLabel listTitle = new JLabel("周边 BLE 设备（水控表广播 FFF0）");
        listTitle.setForeground(new Color(0x66, 0x66, 0x66));
        listTitle.setFont(listTitle.getFont().deriveFont(13f));
        listTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        topPanel.add(listTitle);

        root.add(topPanel, BorderLayout.NORTH);

        deviceList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        deviceList.setCellRenderer(new DeviceCellRenderer());
        JScrollPane scrollPane = new JScrollPane(deviceList);
        scrollPane.setBorder(BorderFactory.createLineBorder(new Color(0xD0, 0xD0, 0xD0)));
        root.add(scrollPane, BorderLayout.CENTER);

        setContentPane(root);
    }

    private void bindEvents() {
        btnQr.addActionListener(event -> openQrDialog());
        btnManual.addActionListener(event -> askManualNumber());
        btnSettings.addActionListener(event -> {
            SettingsDialog dialog = new SettingsDialog(this);
            dialog.setVisible(true);
            refreshLastDevice();
        });
        btnScan.addActionListener(event -> {
            if (scanning) {
                stopScan();
                statusLabel.setText("已停止扫描");
            } else {
                targetDeviceNumber = null;
                startScan();
            }
        });

        lastDevice.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                connectLastDevice();
            }
        });

        deviceList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 1) {
                    connectSelectedDevice();
                }
            }
        });
        deviceList.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "connectSelected");
        deviceList.getActionMap().put("connectSelected", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                connectSelectedDevice();
            }
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowActivated(WindowEvent event) {
                refreshLastDevice();
            }

            @Override
            public void windowClosing(WindowEvent event) {
                scanner.close();
            }
        });
    }

    private void handleDeviceFound(DeviceItem item) {
        if (!scanning) {
            return;
        }
        found.put(item.address(), item);
        List<DeviceItem> sorted = new ArrayList<>(found.values());
        sorted.sort(Comparator.comparingInt(DeviceItem::rssi).reversed());
        deviceModel.clear();
        for (DeviceItem device : sorted) {
            deviceModel.addElement(device);
        }

        Integer target = targetDeviceNumber;
        if (target != null && target.equals(item.deviceNumber())) {
            stopScan();
            connect(item);
        }
    }

    private void startScan() {
        if (scanning) {
            return;
        }
        found.clear();
        deviceModel.clear();
        scanning = true;
        btnScan.setText("停止扫描");
        statusLabel.setText("正在扫描 BLE 设备…");
        scanner.start();
    }

    private void stopScan() {
        scanning = false;
        btnScan.setText("开始扫描");
        scanner.stop();
    }

    private void scanStarted() {
        if (!scanning) {
            return;
        }
        btnScan.setText("停止扫描");
    }

    private void beginScanForTarget(int number) {
        targetDeviceNumber = number;
        if (scanning) {
            stopScan();
        }
        startScan();
    }

    private void connectSelectedDevice() {
        DeviceItem item = deviceList.getSelectedValue();
        if (item != null) {
            connect(item);
        }
    }

    private void connectLastDevice() {
        Integer number = Prefs.lastDeviceNumber();
        if (number == null) {
            refreshLastDevice();
            return;
        }
        statusLabel.setText("上次设备编号 " + number + "，正在扫描匹配设备…");
        beginScanForTarget(number);
        statusLabel.setText("上次设备编号 " + number + "，正在扫描匹配设备…");
    }

    private void refreshLastDevice() {
        Integer number = Prefs.lastDeviceNumber();
        if (number == null) {
            lastSection.setVisible(false);
        } else {
            lastSection.setVisible(true);
            lastDevice.setText("编号 " + number + "（点击连接）");
        }
        topPanel.revalidate();
        topPanel.repaint();
    }

    private void connect(DeviceItem item) {
        Integer number = targetDeviceNumber != null ? targetDeviceNumber : item.deviceNumber();
        if (number == null) {
            statusLabel.setText("未识别设备编号，请先扫码或手动输入编号");
            JOptionPane.showMessageDialog(this,
                    "未识别到设备编号。请使用“扫码连接”或“手动输入编号”后再连接。",
                    "无法连接", JOptionPane.WARNING_MESSAGE);
            return;
        }
        stopScan();
        new ControlFrame(item, number).setVisible(true);
    }

    private void openQrDialog() {
        QrScanDialog dialog = new QrScanDialog(this, this::handleQr);
        dialog.setVisible(true);
    }

    private void askManualNumber() {
        String input = (String) JOptionPane.showInputDialog(
                this,
                "设备编号（数字）",
                "手动输入设备编号",
                JOptionPane.QUESTION_MESSAGE,
                null,
                null,
                ""
        );
        if (input == null) {
            return;
        }
        Integer number = parseNumber(input);
        if (number == null) {
            statusLabel.setText("请输入数字设备编号");
            JOptionPane.showMessageDialog(this, "请输入数字设备编号", "输入有误",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        statusLabel.setText("目标编号 " + number + "，正在扫描匹配设备…");
        beginScanForTarget(number);
        statusLabel.setText("目标编号 " + number + "，正在扫描匹配设备…");
    }

    private void handleQr(String content) {
        Integer number = parseDeviceNumberContent(content);
        if (number == null) {
            statusLabel.setText("二维码中没有设备编号");
            JOptionPane.showMessageDialog(this, "二维码中没有设备编号：" + content,
                    "扫码结果", JOptionPane.WARNING_MESSAGE);
            return;
        }
        statusLabel.setText("二维码编号 " + number + "，正在扫描匹配设备…");
        beginScanForTarget(number);
        statusLabel.setText("二维码编号 " + number + "，正在扫描匹配设备…");
    }

    private static Integer parseDeviceNumberContent(String content) {
        if (content == null) {
            return null;
        }
        String last = content;
        int equalIndex = content.lastIndexOf('=');
        if (equalIndex >= 0) {
            last = content.substring(equalIndex + 1);
        }
        Integer number = parseNumber(last);
        return number != null ? number : parseNumber(content);
    }

    private static Integer parseNumber(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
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

    private static final class DeviceCellRenderer extends JPanel implements ListCellRenderer<DeviceItem> {

        private final JLabel nameLabel = new JLabel();
        private final JLabel infoLabel = new JLabel();

        private DeviceCellRenderer() {
            setLayout(new BorderLayout(0, 2));
            setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
            nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 14f));
            infoLabel.setFont(infoLabel.getFont().deriveFont(11f));
            add(nameLabel, BorderLayout.NORTH);
            add(infoLabel, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(
                JList<? extends DeviceItem> list,
                DeviceItem item,
                int index,
                boolean selected,
                boolean hasFocus
        ) {
            setOpaque(true);
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            Color foreground = selected ? list.getSelectionForeground() : list.getForeground();
            nameLabel.setForeground(foreground);
            infoLabel.setForeground(selected ? foreground : new Color(0x66, 0x66, 0x66));
            if (item == null) {
                nameLabel.setText("");
                infoLabel.setText("");
            } else {
                nameLabel.setText(item.displayName());
                infoLabel.setText("编号 " + (item.deviceNumber() == null ? "?" : item.deviceNumber())
                        + "   RSSI " + item.rssi() + "   " + item.address());
            }
            return this;
        }
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // 使用 Swing 默认外观
        }
        SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }
}
