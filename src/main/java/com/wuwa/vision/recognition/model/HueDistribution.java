package com.wuwa.vision.recognition.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 圆环区域的 Hue 通道直方图及 S/V 均值。
 *
 * <p>OpenCV H 范围 0~179，共 180 个 bin。
 * 每个 bin 的值表示该色相区间的像素数量。
 * 携带 S/V 均值用于激发态有效性过滤（排除灰/白/黑）。
 */
@Getter
@AllArgsConstructor
public class HueDistribution {

    /**
     * 180 bins，索引 = OpenCV H 值，值 = 像素数
     */
    private final int[] histogram;

    /**
     * 参与统计的总像素数
     */
    private final int totalPixels;

    /**
     * Saturation 均值（0~255），用于排除灰色/白色
     */
    private final double meanS;

    /**
     * Value 均值（0~255），用于排除黑色
     */
    private final double meanV;
}
