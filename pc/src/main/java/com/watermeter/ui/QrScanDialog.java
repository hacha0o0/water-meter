package com.watermeter.ui;

import com.watermeter.core.QrDecoder;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * PC 端扫码窗口：原 Android 版使用相机实时扫码，
 * 桌面端改为选择二维码 / 条码图片后识别。
 */
public final class QrScanDialog extends JDialog {

    private final Consumer<String> onDecoded;
    private final JLabel previewLabel = new JLabel("尚未选择图片", SwingConstants.CENTER);
    private final JLabel statusLabel = new JLabel("请选择包含水表二维码 / 条形码的图片");

    public QrScanDialog(Frame owner, Consumer<String> onDecoded) {
        super(owner, "扫码连接", true);
        this.onDecoded = onDecoded;
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        setResizable(false);

        previewLabel.setPreferredSize(new Dimension(360, 240));
        previewLabel.setBorder(BorderFactory.createLineBorder(new Color(0xD0, 0xD0, 0xD0)));
        previewLabel.setForeground(new Color(0x66, 0x66, 0x66));

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        JLabel hint = new JLabel("选择水表上的二维码 / 条形码图片，识别后自动按编号扫描设备");
        content.add(hint, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 8));
        center.add(previewLabel, BorderLayout.CENTER);
        center.add(statusLabel, BorderLayout.SOUTH);
        content.add(center, BorderLayout.CENTER);

        JButton btnPick = new JButton("选择图片…");
        JButton btnCancel = new JButton("取消");
        btnPick.addActionListener(event -> chooseImage());
        btnCancel.addActionListener(event -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(btnPick);
        buttons.add(btnCancel);
        content.add(buttons, BorderLayout.SOUTH);

        setContentPane(content);
        pack();
        setLocationRelativeTo(owner);
    }

    private void chooseImage() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择二维码 / 条形码图片");
        chooser.setFileFilter(new FileNameExtensionFilter(
                "图片文件 (*.png, *.jpg, *.jpeg, *.bmp, *.gif)",
                "png", "jpg", "jpeg", "bmp", "gif"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        showPreview(file);
        statusLabel.setText("正在识别…");
        try {
            String text = QrDecoder.decode(file);
            if (text == null) {
                statusLabel.setText("图片里没有识别到二维码 / 条形码");
                return;
            }
            statusLabel.setText("识别成功：" + text);
            onDecoded.accept(text);
            dispose();
        } catch (IOException e) {
            statusLabel.setText("图片读取失败：" + e.getMessage());
        }
    }

    private void showPreview(File file) {
        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null) {
                previewLabel.setText("无法预览该图片");
                previewLabel.setIcon(null);
                return;
            }
            int maxWidth = 360;
            int maxHeight = 240;
            double scale = Math.min((double) maxWidth / image.getWidth(),
                    (double) maxHeight / image.getHeight());
            scale = Math.min(1.0, scale);
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
            Image scaled = image.getScaledInstance(width, height, Image.SCALE_SMOOTH);
            previewLabel.setText("");
            previewLabel.setIcon(new ImageIcon(scaled));
        } catch (IOException e) {
            previewLabel.setText("无法预览该图片");
            previewLabel.setIcon(null);
        }
    }
}
