package com.wuwa.vision.recognition.model;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 图像匹配结果。
 */
@Data
@AllArgsConstructor
public class MatchResult {

    /**
     * 模板文件名
     */
    private String templateName;

    /**
     * 匹配到的 X 坐标（屏幕绝对坐标）
     */
    private int x;

    /**
     * 匹配到的 Y 坐标（屏幕绝对坐标）
     */
    private int y;

    /**
     * 匹配置信度 0.0~1.0
     */
    private double confidence;

    /**
     * 匹配时使用的缩放比例（1.0 = 原始尺寸）
     */
    private double scale;

    /**
     * 置信度是否达到阈值
     */
    public boolean isMatch(double threshold) {
        return confidence >= threshold;
    }

    @Override
    public String toString() {
        return String.format("Match[%s @(%d,%d) conf=%.3f scale=%.2f]",
                templateName, x, y, confidence, scale);
    }
}
