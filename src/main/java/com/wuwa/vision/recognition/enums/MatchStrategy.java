package com.wuwa.vision.recognition.enums;

/**
 * 模板匹配策略枚举。
 *
 * <p>策略平级、独立，对应不同的图像预处理和 matchTemplate 模式。
 * 在轴 JSON 的 trigger 中通过 {@code "strategy"} 字段指定，
 * 未指定或无效时按 COMBINED 策略处理（颜色/白形 + 边缘取最优）。
 */
public enum MatchStrategy {

    /**
     * 纯颜色匹配：BGR 直接 matchTemplate(TM_CCOEFF_NORMED)，忽略 mask
     */
    COLOR("颜色"),

    /**
     * 带遮罩颜色匹配：BGR + alpha mask → matchTemplate(TM_CCORR_NORMED)
     */
    COLOR_MASK("颜色+遮罩"),

    /**
     * 白色遮罩匹配：HSV 提取亮区二值图 × alpha mask → matchTemplate(TM_CCORR_NORMED)
     */
    WHITE_MASK("白色遮罩"),

    /**
     * 边缘匹配：Canny 轮廓匹配，对亮度/颜色变化不敏感
     */
    EDGE("边缘"),

    /**
     * 普通激发态
     */
    ENHANCED("激发态"),
    /**
     * 超级激发态
     */
    SUPER_ENHANCED("超级激发态");

    /**
     * 策略中文显示名，用于日志输出。
     */
    public final String displayName;

    MatchStrategy(String displayName) {
        this.displayName = displayName;
    }

    /**
     * 从字符串解析策略，大小写不敏感。未知字符串返回 null。
     */
    public static MatchStrategy fromString(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
