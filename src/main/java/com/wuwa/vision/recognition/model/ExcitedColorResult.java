package com.wuwa.vision.recognition.model;

import com.wuwa.vision.recognition.HSVStatistics;
import com.wuwa.vision.recognition.enums.ExcitedColor;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 激发态颜色检测结果。
 *
 * <p>包含检测到的属性颜色列表和统计信息。
 * 支持多颜色检测（如红+紫混合边框），按占比降序排列。
 */
@Data
@AllArgsConstructor
public class ExcitedColorResult {

    /**
     * HSV 统计信息
     */
    private HSVStatistics statistics;

    /**
     * 是否有效（通过所有前置检查）
     */
    private boolean valid;

    /**
     * 无效原因（仅在 valid=false 时有值）
     */
    private String invalidReason;

    /**
     * 检测到的颜色列表（按占比降序），可能包含多个属性
     */
    private List<DetectedColor> detectedColors;

    /**
     * 整体置信度（匹配像素 / 边框总像素），由外部计算后设置
     */
    private double primaryConfidence;

    // ── 静态工厂方法 ────────

    /**
     * 创建无效检测结果（前置检查未通过）。
     */
    public static ExcitedColorResult invalid(HSVStatistics stats, String reason) {
        return new ExcitedColorResult(stats, false, reason, Collections.emptyList(), 0);
    }

    /**
     * 创建多颜色检测结果。
     */
    public static ExcitedColorResult ofMulti(List<DetectedColor> detectedColors, HSVStatistics stats) {
        if (detectedColors.isEmpty()) {
            return invalid(stats, "未检测到匹配的属性颜色");
        }
        return new ExcitedColorResult(stats, true, null, detectedColors, 0);
    }

    /**
     * 获取主色（占比最高的颜色），无检测结果时返回 UNKNOWN。
     */
    public ExcitedColor getPrimaryColor() {
        return detectedColors.isEmpty() ? ExcitedColor.UNKNOWN : detectedColors.get(0).getColor();
    }

    /**
     * 获取整体置信度（匹配像素 / 边框总像素）。
     */
    public double getPrimaryConfidence() {
        return primaryConfidence;
    }

    /**
     * 获取主色名称（如 "红色-火"）。
     */
    public String getColorDisplayName() {
        return getPrimaryColor().getDisplayName();
    }

    /**
     * 格式化输出，方便日志和调试。
     */
    public String toDebugString() {
        StringBuilder sb = new StringBuilder();
        sb.append("检测结果[");
        sb.append(valid ? "有效" : "无效:");
        if (!valid) {
            sb.append(invalidReason);
            sb.append(" ");
        }

        if (detectedColors != null && !detectedColors.isEmpty()) {
            sb.append("属性=").append(
                    detectedColors.stream()
                            .map(d -> String.format("%s(%.0f%%)", d.getColor().getDisplayName(), d.getRatio() * 100))
                            .collect(Collectors.joining("+")));
            sb.append(" conf=").append(String.format("%.4f", getPrimaryConfidence()));
        } else {
            sb.append("属性=无");
        }

        if (statistics != null) {
            sb.append(" | ");
            sb.append(String.format("S=%.1f V=%.1f",
                    statistics.getMeanS(),
                    statistics.getMeanV()));
            sb.append(String.format(" pixels=%d", statistics.getValidPixelCount()));
        }
        sb.append("]");
        return sb.toString();
    }
}
