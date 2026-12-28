package com.digitalwardrobe.common;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

/**
 * 本地联调（dev-stub）用的占位图生成；也用于缩略图缩放。
 */
public final class ImageUtil {
    private ImageUtil() {
    }

    /**
     * 生成一张 512x640 的占位 PNG（用于模拟试穿结果）。
     */
    public static byte[] placeholderPng(String text) {
        try {
            int w = 512;
            int h = 640;
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0, 0, new Color(0xE8F0FE), 0, h, new Color(0xC9D8F0)));
            g.fillRect(0, 0, w, h);
            g.setColor(new Color(0x2B4C7E));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 34));
            g.drawString("数字衣橱 · 试穿效果", 86, 280);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 22));
            g.setColor(new Color(0x5A6B85));
            String t = text == null ? "" : text;
            if (t.length() > 28) {
                t = t.substring(0, 28);
            }
            g.drawString(t, 86, 330);
            g.drawString("（本地联调占位图）", 86, 370);
            g.dispose();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("生成占位图失败", e);
        }
    }

    /**
     * 缩放生成缩略图（最长边 maxSide），失败时返回原图字节。
     */
    public static byte[] thumbnail(byte[] original, String ext, int maxSide) {
        try {
            BufferedImage src = ImageIO.read(new java.io.ByteArrayInputStream(original));
            if (src == null) {
                return original;
            }
            int w = src.getWidth();
            int h = src.getHeight();
            double scale = Math.min(1.0, (double) maxSide / Math.max(w, h));
            if (scale >= 1.0) {
                return original;
            }
            int nw = Math.max(1, (int) Math.round(w * scale));
            int nh = Math.max(1, (int) Math.round(h * scale));
            BufferedImage dst = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = dst.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, nw, nh, Color.WHITE, null);
            g.dispose();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            String format = "png".equalsIgnoreCase(ext) ? "png" : "jpg";
            if (!ImageIO.write(dst, format, out)) {
                ImageIO.write(dst, "jpg", out);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return original;
        }
    }
}
