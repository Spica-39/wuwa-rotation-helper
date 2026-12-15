package com.wuwa.vision.engine.model;

import lombok.Data;

/**
 * 轴内单个角色的属性达标要求（纯提示元数据，引擎执行时不读取）。
 *
 * <pre>
 *   { "characterName": "今汐", "stat": "ENERGY_REGEN", "op": "GTE", "value": 140.12 }
 * </pre>
 *
 * <p>展示层按 {@code op} + {@code value} 渲染，如 {@code ≥140.12%}、{@code <130.09%}。
 */
@Data
public class StatRequirement {

    /**
     * 角色名称，与 characterSequences[].characterName 对应
     */
    private String characterName;

    /**
     * 属性标识，如 ENERGY_REGEN（共鸣效率）
     */
    private String stat;

    /**
     * 操作符：GTE（≥）/ GT（>）/ LTE（≤）/ LT（<）/ EQ（=）
     */
    private String op;

    /**
     * 阈值数值。共鸣效率以 % 计，如 140.12 表示 140.12%
     */
    private Double value;
}
