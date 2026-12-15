package com.wuwa.vision.recognition;

import com.wuwa.vision.recognition.model.HueDistribution;
import lombok.Data;

/**
 * HSV 色彩统计结果。
 *
 * <p>包含 S/V 通道的均值和标准差（线性统计），
 * 以及 Hue 直方图（用于峰值检测，替代原环状均值方案）。
 */
@Data
public class HSVStatistics {

    public HSVStatistics(double meanS, double stdS,
                         double meanV, double stdV,
                         int validPixelCount,
                         HueDistribution hueDistribution) {
        this.meanS = meanS;
        this.stdS = stdS;
        this.meanV = meanV;
        this.stdV = stdV;
        this.validPixelCount = validPixelCount;
        this.hueDistribution = hueDistribution;
    }

    // ── Saturation（饱和度）──

    /**
     * Saturation 均值，0~255
     */
    private double meanS;

    /**
     * Saturation 标准差
     */
    private double stdS;

    // ── Value（明度）──

    /**
     * Value 均值，0~255
     */
    private double meanV;

    /**
     * Value 标准差
     */
    private double stdV;

    // ── 有效像素 ──

    /**
     * 参与统计的有效像素数量（mask 中白色区域的像素数）
     */
    private int validPixelCount;

    /**
     * Hue 直方图，用于多颜色峰值分析
     */
    private HueDistribution hueDistribution;

    @Override
    public String toString() {
        return String.format(
                "HSVStats[S=%.1f±%.1f V=%.1f±%.1f pixels=%d]",
                meanS, stdS, meanV, stdV, validPixelCount);
    }
}
