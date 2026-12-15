package com.wuwa.vision.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 扫描报告回填 multi-scale 的响应 VO（{@code POST /api/match-scan/apply}）。
 * 请求侧参数为 {@code write}（缺省 false 不落盘）；响应里的 {@code dryRun} 表示本次是否只算不写。
 *
 * <p>每组给出 before/after 对比（old* = 当前生效值，new* = 按扫描报告计算值），
 * 以及参与计算的用例明细，便于回填前人工复核。
 * {@link JsonInclude.Include#NON_NULL} 自动省略空字段。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MatchScanApplyVO {

    /**
     * 状态：computed = 仅计算（未落盘）；applied = 已落盘并内存生效。
     */
    private String status;

    /**
     * 是否只算不写（true = 本次未落盘，即请求时 write=false）。
     */
    private Boolean dryRun;

    /**
     * 实际读取的扫描报告文件名（config/scans/ 下）。
     */
    private String reportFile;

    /**
     * 报告里的扫描时间（yyyy-MM-dd HH:mm:ss）。
     */
    private String scanTime;

    /**
     * 本次计算的宽度上限（步数，含首尾）——服务端内部常量，仅回显供查看。
     */
    private Integer maxSteps;

    /**
     * 各组回填结果。
     */
    private List<Group> groups;

    /**
     * 单个 multi-scale 分组的回填结果。
     */
    @Data
    @Accessors(chain = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Group {

        /**
         * 分组名（match-settings.json multi-scale 节的键）：white-mask / color-mask / echo。
         */
        private String group;

        /**
         * 对应的配置键（同报告 suggestion.targetConfig 写法）。
         */
        private String targetConfig;

        /**
         * 是否算出结果（false = 组被跳过，见 warnings，不参与回填）。
         */
        private boolean computed;

        /**
         * 当前生效 min-scale。
         */
        private Double oldMin;

        /**
         * 当前生效 max-scale。
         */
        private Double oldMax;

        /**
         * 当前生效 scale-step。
         */
        private Double oldStep;

        /**
         * 计算得到的 min-scale。
         */
        private Double newMin;

        /**
         * 计算得到的 max-scale。
         */
        private Double newMax;

        /**
         * 计算得到的 scale-step（沿用报告步进）。
         */
        private Double newStep;

        /**
         * 新范围的尺度数（含首尾，运行时逐尺度扫描的次数上限）。
         */
        private Integer steps;

        /**
         * strategies 过滤后的平台并集下界（未收紧前的原始范围）。
         */
        private Double plateauMin;

        /**
         * strategies 过滤后的平台并集上界。
         */
        private Double plateauMax;

        /**
         * 平台并集的尺度数（未收紧前）。
         */
        private Integer plateauSteps;

        /**
         * 是否触发了宽度上限收紧（平台并集超过 maxSteps）。
         */
        private boolean capped;

        /**
         * 警示信息（组被跳过 / 峰值低于阈值 / 峰值贴扫描边界等）。
         */
        private List<String> warnings;

        /**
         * 参与计算的用例明细。
         */
        private List<CaseInfo> cases;
    }

    /**
     * 单个用例在本次计算中的取值依据。
     */
    @Data
    @Accessors(chain = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class CaseInfo {

        /**
         * 用例名。
         */
        private String name;

        /**
         * 模板类型（ECHO / SKILL / HEAD）。
         */
        private String type;

        /**
         * 匹配策略（WHITE_MASK / COLOR_MASK）。
         */
        private String strategy;

        /**
         * 扫描判定是否通过。
         */
        private boolean passed;

        /**
         * 扫描时使用的判定阈值（= 运行时 thresholdFor(strategy)，即 strategies 节点值）。
         */
        private double threshold;

        /**
         * 峰值尺度。
         */
        private Double peakScale;

        /**
         * 峰值匹配度。
         */
        private Double peakConfidence;

        /**
         * 该用例的过阈平台下界（含峰值邻域连续 conf ≥ threshold 的区间）。
         */
        private Double plateauMin;

        /**
         * 该用例的过阈平台上界。
         */
        private Double plateauMax;

        /**
         * 单用例备注（如峰值低于阈值只保峰值）。
         */
        private String note;
    }

    /**
     * 可用扫描报告条目（{@code GET /api/match-scan/reports}）。
     */
    @Data
    @Accessors(chain = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ReportBrief {

        /**
         * 报告文件名（config/scans/ 下，apply 接口的 reportFile 入参）。
         */
        private String name;

        /**
         * 报告内记录的扫描时间（解析失败为 null）。
         */
        private String scanTime;

        /**
         * 文件修改时间（ISO-8601）。
         */
        private String lastModified;

        /**
         * 文件大小（字节）。
         */
        private Long sizeBytes;
    }
}
