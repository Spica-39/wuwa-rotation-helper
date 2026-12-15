package com.wuwa.vision.config.model;

import java.awt.Dimension;
import java.awt.Rectangle;

/**
 * 单个截取区域的覆盖值（{@code config/capture-regions.json} 中的一节）。
 *
 * <p>x/y/w/h 一律为 0~1 的屏幕比例，适配任意分辨率。
 *
 * <p>超出屏幕的部分由 {@code RobotCapture} 的 {@code Rectangle.intersection} 自动裁剪，
 * 因此不要求 {@code x+w<=1}。
 *
 * <p>不可变值对象；非法参数在 {@link #of} 构造时即抛 {@link IllegalArgumentException}
 * （API 层转 400，配置文件加载期转 warn + 跳过该节）。
 */
public final class RegionConfigInfo {

    private final double x;
    private final double y;
    private final double w;
    private final double h;

    private RegionConfigInfo(double x, double y, double w, double h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    /**
     * 校验并构造：x,y ∈ [0,1]，w,h ∈ (0,1]。
     *
     * @throws IllegalArgumentException 参数非法（文案含字段名，便于 API 直接透出）
     */
    public static RegionConfigInfo of(double x, double y, double w, double h) {
        if (x < 0 || x > 1) throw new IllegalArgumentException("x 必须在 0.0 ~ 1.0 之间");
        if (y < 0 || y > 1) throw new IllegalArgumentException("y 必须在 0.0 ~ 1.0 之间");
        if (w <= 0 || w > 1) throw new IllegalArgumentException("w 必须在 (0.0, 1.0] 之间");
        if (h <= 0 || h > 1) throw new IllegalArgumentException("h 必须在 (0.0, 1.0] 之间");
        return new RegionConfigInfo(x, y, w, h);
    }

    /**
     * 换算为当前屏幕尺寸下的实际像素区域。
     *
     * <p>用 {@code Math.round} 而非截断：种子文件由像素矩形反除生成（4 位小数），
     * round 能精确还原回原整数像素，保证"文件 = 枚举计算结果"的拷贝关系成立。
     * 宽高钳制到至少 1px，避免极小比例截出 0 尺寸图像。
     */
    public Rectangle toRect(Dimension screen) {
        int px = (int) Math.round(screen.width * x);
        int py = (int) Math.round(screen.height * y);
        int pw = (int) Math.round(screen.width * w);
        int ph = (int) Math.round(screen.height * h);
        return new Rectangle(px, py, Math.max(1, pw), Math.max(1, ph));
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getW() {
        return w;
    }

    public double getH() {
        return h;
    }

    @Override
    public String toString() {
        return "RegionConfigInfo{x=" + x + " y=" + y + " w=" + w + " h=" + h + "}";
    }
}
