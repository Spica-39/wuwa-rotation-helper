package com.wuwa.vision.recognition.model;

import com.wuwa.vision.recognition.enums.ExcitedColor;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 激发态检测到的单个颜色峰。
 *
 * <p>一次检测可能返回多个峰（如火+雷混合边框），
 * 每个峰独立匹配最近的属性颜色。
 */
@Getter
@AllArgsConstructor
public class DetectedColor {

    /**
     * 匹配到的属性颜色
     */
    private final ExcitedColor color;

    /**
     * 峰值色相，OpenCV H 范围 0~179
     */
    private final double hue;

    /**
     * 该颜色占圆环彩色像素的比例 (0.0~1.0)
     */
    private final double ratio;

    /**
     * 匹配置信度 (0.0~1.0)
     */
    private final double confidence;

    @Override
    public String toString() {
        return String.format("%s(H=%.0f, %.0f%%, conf=%.2f)",
                color.getDisplayName(), hue, ratio * 100, confidence);
    }
}
