package com.wuwa.vision.matchscan.model;

import lombok.Data;

import java.util.List;

/**
 * 匹配标定用例文件（{@code config/match-cases.json}）的根结构。
 *
 * <p>形态对齐轴文件：camelCase 字段、模板路径写法一致；但只服务匹配标定，
 * 不含任何轴执行逻辑。执行一次标定 = 按用例里出现的 region 自动截屏
 * （每个区域只截一次），逐用例做全尺度扫描，输出"尺度 → 匹配度"曲线
 * （见 {@link MatchScanReport}）。
 */
@Data
public class MatchScanCases {

    /**
     * 标定批次名（可选，写入报告便于区分）。
     */
    private String name;

    /**
     * 扫描的尺度范围，缺省 0.2~1.0、步进 0.01。
     */
    private ScaleRange scaleRange;

    /**
     * 用例列表。
     */
    private List<MatchScanCase> cases;

    /**
     * 尺度扫描范围（字段名对齐 match-settings.json 的 multi-scale 节语义）。
     */
    @Data
    public static class ScaleRange {

        /**
         * 最小缩放比例。
         */
        private double minScale = 0.2;

        /**
         * 最大缩放比例。
         */
        private double maxScale = 1.0;
    }
}
