package com.wuwa.vision.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 轴摘要视图 — {@code GET /api/rotations} 列表项的响应。
 *
 * <p>仅包含轴的基本元信息和统计数据，不含完整动作序列。
 * 完整数据通过 {@code GET /api/rotations/{key}} 获取
 * （直接返回 {@link com.wuwa.vision.engine.model.Rotation} 实体）。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
public class RotationSummaryVO {

    /**
     * 存储 key（文件名去掉 .json 后缀），也是轴管理唯一使用的标识。
     */
    private String id;

    /**
     * 兼容字段，与 id（文件名）相同；前端不再读取它做识别或展示。
     */
    private String name;

    /**
     * 作者 / 创建者
     */
    private String author;

    /**
     * 适配的游戏版本号
     */
    private String gameVersion;

    /**
     * 创建时间（yyyy-MM-dd HH:mm:ss，本地时间）
     */
    private String createdAt;

    /**
     * 最后保存时间（yyyy-MM-dd HH:mm:ss，本地时间）
     */
    private String updatedAt;

    /**
     * 队伍角色名称列表（从 characterSequences 提取）
     */
    private List<String> characters;

    /**
     * 角色数量
     */
    private int characterCount;

    /**
     * 动作总数（各角色 sequences 内 actions 数量之和）
     */
    private int stepCount;
}
