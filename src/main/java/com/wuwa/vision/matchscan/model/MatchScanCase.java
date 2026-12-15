package com.wuwa.vision.matchscan.model;

import lombok.Data;

/**
 * 匹配标定用例 —— 轴文件条件节点（ready/trigger）的"纯匹配"子集。
 *
 * <p>只保留匹配所需的字段（file / mask / strategy），不含 type、key 等轴逻辑字段。
 * 文件/蒙版路径格式与轴文件完全一致（{@code templates/} 下的相对路径，
 * 如 {@code characters/Changli/SkillIconChangli-E_white.png}）。
 */
@Data
public class MatchScanCase {

    /**
     * 用例名（报告与日志标识）。
     */
    private String name;

    /**
     * 模板类型（必填）：{@code ECHO} = 声骸（原图较大，如 256x256，
     * 对应 match-settings 的 echo-min/max-scale）；{@code SKILL} = 技能图标
     * （对应 min/max-scale）；{@code HEAD} = 角色头像（char_switch 区域专用，
     * 对应 min/max-scale）。大小写不敏感。
     */
    private String type;

    /**
     * 模板 BGR 图路径（{@code templates/} 下相对路径，与轴文件 {@code file} 字段同格式）。
     */
    private String file;

    /**
     * 蒙版图路径（{@code templates/} 下相对路径，与轴文件 {@code mask} 字段同格式）。
     * WHITE_MASK / COLOR_MASK 两个策略都依赖蒙版，必填。
     */
    private String mask;

    /**
     * 匹配策略，仅支持 {@code WHITE_MASK} / {@code COLOR_MASK}（大小写不敏感）。
     */
    private String strategy;

    /**
     * 预期结果：{@code match} = 场景中应匹配到（默认）；{@code no-match} = 不应匹配到。
     * 用于报告的通过判定，并且只有 expect=match 的用例参与多尺度范围建议。
     */
    private String expect = "match";

    /**
     * 判定阈值覆盖（可选）。缺省使用 match-settings.json 中该策略的阈值。
     */
    private Double threshold;

    /**
     * 匹配区域（必填），取值同 {@code CaptureRegion}：
     * {@code full} / {@code skill_bar} / {@code char_status} / {@code char_switch} /
     * {@code center} / {@code left_half} / {@code right_half}（大小写不敏感）。
     * 表示"对哪一个区域进行匹配"：每个区域只截取/裁剪一次，同区域用例共用这张区域图。
     */
    private String region;
}
