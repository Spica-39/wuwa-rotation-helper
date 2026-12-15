package com.wuwa.vision.capture;

import lombok.Getter;

import java.awt.*;
import java.util.function.Function;

/**
 * 预定义的屏幕截取区域。
 * <p>
 * 所有区域使用<b>比例</b>计算，自动适配任意分辨率（1080p / 2K / 4K / 带鱼屏）。
 *
 * <pre>{@code
 *   Rectangle r = CaptureRegion.SKILL_BAR.toBounds(screenSize);
 *   BufferedImage img = capture.capture(r);
 * }</pre>
 */
@Getter
public enum CaptureRegion {

    /**
     * 全屏
     */
    FULL_SCREEN("FULL", "全屏", CaptureRegion::fullScreen),

    /**
     * 技能栏区域（屏幕右下角，宽50% × 高22%）。
     * 鸣潮的技能图标、角色头像、冷却数字都在右下角这一小块，
     * 不需要截全宽——大幅减少截图像素，提升识别速度。
     */
    SKILL_BAR("SKILL_BAR", "技能栏", CaptureRegion::skillBar),

    /**
     * 人物状态栏区域（屏幕底部中央，宽40% × 高15%）。
     * 鸣潮当前角色的 HP 条、体力条、共鸣能量等状态显示在底部正中。
     */
    CHAR_STATUS("CHAR_STATUS", "人物状态栏", CaptureRegion::charStatus),

    /**
     * 角色切换栏区域（屏幕右侧竖排，宽10% × 高45%）。
     * 鸣潮队伍中其他角色的头像列表，用于检测切人 CD、头像高亮等。
     */
    CHAR_SWITCH("CHAR_SWITCH", "角色切换栏", CaptureRegion::charSwitch),

    /**
     * 屏幕中间偏上区域——大招动画、共鸣解放提示通常在这里
     */
    CENTER("CENTER", "屏幕中部", CaptureRegion::center),

    /**
     * 屏幕左半区——部分角色的状态图标、buff 列表
     */
    LEFT_HALF("LEFT_HALF", "左半屏", CaptureRegion::leftHalf),

    /**
     * 屏幕右半区——队伍角色头像列表
     */
    RIGHT_HALF("RIGHT_HALF", "右半屏", CaptureRegion::rightHalf);


    /**
     * 区域标识（英文 key，用于 API 和序列化）
     */
    private final String key;

    /**
     * 中文显示名
     */
    private final String displayName;

    /**
     * 根据屏幕尺寸计算实际像素区域
     */
    private final Function<Dimension, Rectangle> boundsResolver;

    CaptureRegion(String key, String displayName,
                  Function<Dimension, Rectangle> boundsResolver) {
        this.key = key;
        this.displayName = displayName;
        this.boundsResolver = boundsResolver;
    }

    /**
     * 根据给定屏幕尺寸计算实际像素区域
     */
    public Rectangle toBounds(Dimension screen) {
        return boundsResolver.apply(screen);
    }

    /**
     * 根据 key 获取枚举（大小写不敏感）。
     * <p>
     * 输入会先做归一化处理：转大写、将连字符和空格替换为下划线，
     * 因此 {@code "skill_bar"}、{@code "skill-bar"}、{@code "skill bar"} 均可匹配。
     *
     * @param key 区域标识，如 "FULL", "SKILL_BAR", "CHAR_STATUS", "CHAR_SWITCH" 等
     * @return 匹配的 CaptureRegion，未匹配时返回 FULL_SCREEN
     */
    public static CaptureRegion from(String key) {
        if (key == null || key.isEmpty()) {
            return FULL_SCREEN;
        }
        String n = key.toUpperCase().replace('-', '_').replace(' ', '_');
        for (CaptureRegion region : values()) {
            if (region.key.equalsIgnoreCase(n)) {
                return region;
            }
        }
        return FULL_SCREEN;
    }

    // ═══════════════════════════════════════════════
    //  静态边界计算方法（供枚举常量方法引用）
    // ═══════════════════════════════════════════════

    /**
     * 全屏区域：从 (0,0) 到屏幕右下角。
     */
    private static Rectangle fullScreen(Dimension screen) {
        return new Rectangle(0, 0, screen.width, screen.height);
    }

    /**
     * 技能栏区域：屏幕<b>右下角</b>（宽 40% × 高 22%）。
     * <p>
     * 鸣潮的技能图标、角色头像、冷却数字集中在右下角，
     * 只截这一小块比截全宽底部 28% 像素量减少 ~60%，
     * 截屏和模板匹配都更快。
     * <p>
     * 以 1920×1080 为例 → 区域约 768×238（右下角）。
     */
    private static Rectangle skillBar(Dimension screen) {
        int w = (int) (screen.width * 0.40);
        int h = (int) (screen.height * 0.22);
        int x = screen.width - w;          // 靠右
        int y = screen.height - h;         // 靠底
        return new Rectangle(x, y, w, h);
    }

    /**
     * 人物状态栏区域：屏幕<b>底部中央</b>（宽 40% × 高 15%）。
     * <p>
     * 鸣潮当前角色的 HP 条、体力条、共鸣能量等集中在底部正中，
     * 水平居中、贴近底部边缘。
     * <p>
     */
    private static Rectangle charStatus(Dimension screen) {
        int w = (int) (screen.width * 0.25);
        int h = (int) (screen.height * 0.12);
        int x = (screen.width - w) / 2;    // 水平居中
        int y = screen.height - (int) (screen.height * 0.15);         // 靠底
        return new Rectangle(x, y, w, h);
    }

    /**
     * 角色切换栏区域：屏幕<b>右侧竖排</b>（宽 10% × 高 40%）。
     * <p>
     * 鸣潮队伍中其他角色的头像竖排在屏幕右侧，
     * 用于检测切人 CD 状态、头像高亮等。
     * <p>
     */
    private static Rectangle charSwitch(Dimension screen) {
        int w = (int) (screen.width * 0.07);
        int h = (int) (screen.height * 0.35);
        // 靠右
        int x = screen.width - (int) (screen.width * 0.11);
        // 从上方 18% 处开始
        int y = (int) (screen.height * 0.18);
        return new Rectangle(x, y, w, h);
    }

    /**
     * 屏幕中部偏上区域：宽 40% × 高 30%，水平居中、顶部偏移 25%。
     * 适合截取大招动画、共鸣解放提示等居中 UI 元素。
     */
    private static Rectangle center(Dimension screen) {
        int w = (int) (screen.width * 0.4);
        int h = (int) (screen.height * 0.3);
        int x = (screen.width - w) / 2;
        int y = (int) (screen.height * 0.25);
        return new Rectangle(x, y, w, h);
    }

    /**
     * 屏幕左半区：左侧 50%，适合截取状态图标、buff 列表等靠左的 UI。
     */
    private static Rectangle leftHalf(Dimension screen) {
        return new Rectangle(0, 0, screen.width / 2, screen.height);
    }

    /**
     * 屏幕右半区：右侧 50%，适合截取队伍角色头像列表等靠右的 UI。
     */
    private static Rectangle rightHalf(Dimension screen) {
        return new Rectangle(screen.width / 2, 0, screen.width / 2, screen.height);
    }
}
