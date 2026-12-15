package com.wuwa.vision.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 动作视图 — 引擎状态中暴露的单个动作信息。
 *
 * <p>对应 {@link com.wuwa.vision.engine.model.CharacterAction} 实体，
 * 仅暴露前端需要的字段，隐藏内部触发器配置等细节。
 *
 * <p>出现在 {@link EngineStatusVO#currentAction} 和
 * {@link CharacterSeqVO#actions} 中。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
public class ActionVO {

    /**
     * 动作序号（1-based，在角色内部编号）
     */
    private int id;

    /**
     * 按键提示，如 "E", "R", "左键"
     */
    private String key;

    /**
     * 动作名称，如 "共鸣技能", "大招"
     */
    private String name;

    /**
     * 节点类型（BASIC_ATTACK / HEAVY_ATTACK / JUMP / DODGE / SKILL / ULT / ECHO），可空
     */
    private String actionType;

    /**
     * 节点类型中文名（平A / 重击 / 跳跃 / 闪避 / 技能 / 大招 / 声骸技能）
     */
    private String actionTypeName;

    /**
     * 图标文件名，如 "skill_e.png"。为 null 时前端显示文字按键
     */
    private String icon;
}
