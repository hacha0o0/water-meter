package com.watermeter.core;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;

/**
 * PC 端扫码替代方案：从图片中识别二维码 / 一维条码（ZXing）。
 * 原 Android 版使用 CameraX + ML Kit 实时取景，桌面端改为选择图片识别。
 */
public final class QrDecoder {

    private QrDecoder() {
    }

    /**
     * @return 识别到的文本；图片里没有条码时返回 null
     */
    public static String decode(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("图片文件不存在");
        }
        BufferedImage original = ImageIO.read(file);
        if (original == null) {
            throw new IOException("无法读取图片");
        }
        BufferedImage image = scaleDown(original, 2000);
        LuminanceSource source = new BufferedImageLuminanceSource(image);
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        try {
            Result result = new MultiFormatReader().decode(bitmap, hints);
            String text = result.getText();
            return text == null || text.isBlank() ? null : text;
        } catch (NotFoundException e) {
            return null;
        }
    }

    private static BufferedImage scaleDown(BufferedImage original, int maxDimension) {
        int width = original.getWidth();
        int height = original.getHeight();
        int max = Math.max(width, height);
        if (max <= maxDimension) {
            return original;
        }
        double scale = (double) maxDimension / max;
        int newWidth = Math.max(1, (int) Math.round(width * scale));
        int newHeight = Math.max(1, (int) Math.round(height * scale));
        BufferedImage scaled = new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(original, 0, 0, newWidth, newHeight, null);
        } finally {
            g.dispose();
        }
        return scaled;
    }
}
