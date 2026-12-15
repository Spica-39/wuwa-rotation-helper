package com.wuwa.vision.matchscan.model;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 匹配标定报告 —— 写入 {@code config/scans/scan-<时间戳>.json}。
 *
 * <p>核心数据是每个用例的"尺度 → 匹配度"曲线（{@link CaseResult#getCurve()}），
 * 以及按模板类型（SKILL / ECHO）和策略分组的多尺度范围建议（{@link #getSuggestion()}）。
 * 建议仅供参考，不自动写回 match-settings.json。
 */
@Data
public class MatchScanReport {

    /**
     * 扫描时间（yyyy-MM-dd HH:mm:ss）。
     */
    private String scanTime;

    /**
     * 屏幕宽度（像素）。
     */
    private int screenWidth;

    /**
     * 屏幕高度（像素）。
     */
    private int screenHeight;

    /**
     * 本次扫描使用的尺度范围。
     */
    private MatchScanCases.ScaleRange scaleRange;

    /**
     * 扫描步进（固定 0.01 —— 始终用最小步进，保证峰值定位精度）。
     */
    private double scaleStep;

    /**
     * 报告文件路径。
     */
    private String reportFile;

    /**
     * 区域截图：区域标识（如 SKILL_BAR）→ 截图文件路径（config/scans/ 下）。
     */
    private Map<String, String> regionImages;

    /**
     * 各用例的扫描结果（顺序同用例文件）。
     */
    private List<CaseResult> results;

    /**
     * 多尺度范围建议，按模板类型分组：
     * key1 = 类型（SKILL / ECHO），key2 = 策略（WHITE_MASK / COLOR_MASK）。
     */
    private Map<String, Map<String, Suggestion>> suggestion;

    /**
     * 单个尺度的匹配数据点。
     */
    @Data
    public static class ScalePoint {

        /**
         * 缩放比例（扫描请求值）。
         */
        private double scale;

        /**
         * 缩放后模板宽度（像素）。相邻 step 取整后尺寸相同则复用同一次匹配结果。
         */
        private int w;

        /**
         * 缩放后模板高度（像素）。
         */
        private int h;

        /**
         * 匹配度（未匹配到为 0）。
         */
        private double confidence;

        /**
         * 匹配位置 X（未匹配为 0）。
         */
        private int x;

        /**
         * 匹配位置 Y（未匹配为 0）。
         */
        private int y;

        /**
         * 该尺寸的匹配耗时（毫秒）；复用同尺寸结果时为 0。
         */
        private long ms;
    }

    /**
     * 单个用例的扫描结果。
     */
    @Data
    public static class CaseResult {

        /**
         * 用例名。
         */
        private String name;

        /**
         * 模板类型（SKILL / ECHO / HEAD）。
         */
        private String type;

        /**
         * 模板路径（templates/ 下相对路径）。
         */
        private String file;

        /**
         * 蒙版路径（templates/ 下相对路径）。
         */
        private String mask;

        /**
         * 匹配策略。
         */
        private String strategy;

        /**
         * 匹配区域（CaptureRegion，如 skill_bar）。
         */
        private String region;

        /**
         * 预期结果（match / no-match）。
         */
        private String expect;

        /**
         * 判定阈值（含用例覆盖）。
         */
        private double threshold;

        /**
         * 模板原始宽度（像素）。
         */
        private int templateWidth;

        /**
         * 模板原始高度（像素）。
         */
        private int templateHeight;

        /**
         * 是否符合预期：expect=match 时最佳匹配度须达阈值；expect=no-match 时须低于阈值。
         */
        private boolean passed;

        /**
         * 全部尺度的匹配数据（"尺度 → 匹配度"曲线）。
         */
        private List<ScalePoint> curve;

        /**
         * 最佳尺度数据点（全曲线中匹配度最高者）。
         */
        private ScalePoint best;

        /**
         * 本用例全部匹配耗时（毫秒）。
         */
        private long totalMs;
    }

    /**
     * 按模板类型 + 策略汇总的多尺度范围建议。
     */
    @Data
    public static class Suggestion {

        /**
         * 模板类型（SKILL / ECHO / HEAD）。
         */
        private String type;

        /**
         * 策略名。
         */
        private String strategy;

        /**
         * 该建议对应的 match-settings.json 配置键。
         */
        private String targetConfig;

        /**
         * 各用例峰值尺度的最小值。
         */
        private double minPeak;

        /**
         * 各用例峰值尺度的最大值。
         */
        private double maxPeak;

        /**
         * 建议 min-scale（峰值最小值向外扩 0.03 并对齐步进网格，下限 0.05）。
         */
        private double suggestMinScale;

        /**
         * 建议 max-scale（峰值最大值向外扩 0.03 并对齐步进网格）。
         */
        private double suggestMaxScale;

        /**
         * 建议 scale-step（固定 0.01）。
         */
        private double suggestScaleStep;

        /**
         * 各用例的峰值尺度明细。
         */
        private List<CasePeak> casePeaks;

        /**
         * 警示信息（如峰值触及扫描边界），无警示为 null。
         */
        private String warning;
    }

    /**
     * 单个用例的峰值尺度。
     */
    @Data
    public static class CasePeak {

        /**
         * 用例名。
         */
        private String name;

        /**
         * 峰值尺度（匹配度最高的尺度）。
         */
        private double peakScale;

        /**
         * 峰值匹配度。
         */
        private double peakConfidence;
    }
}
