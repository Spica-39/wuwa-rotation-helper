package com.wuwa.vision.engine.model;

import com.wuwa.vision.engine.enums.ActionType;
import com.wuwa.vision.engine.enums.ReadyType;
import com.wuwa.vision.engine.enums.TriggerType;
import lombok.Data;

/**
 * 角色连招中的一个动作。
 *
 * <p>每个动作对应一次按键操作，通过两阶段检测推进：
 * <ol>
 *   <li><b>ready</b> — 检测技能是否可用，满足时显示提示</li>
 *   <li><b>trigger</b> — 检测技能是否已使用，满足时推进到下一个动作</li>
 * </ol>
 *
 * <p>预留 {@link #icon} 字段用于后续图标化展示。
 */
@Data
public class CharacterAction {

    /**
     * 动作序号（1-based，在角色内部编号）
     */
    private int id;

    /**
     * 按键提示，如 "E", "R", "左键"
     */
    private String key;

    /**
     * 动作名，如 "共鸣技能", "大招"
     */
    private String name;

    /**
     * 技能中文名，如 "野火燎原"。
     * <p>由轴编辑器从资产档案 nameCn 带入，与 {@link #name}（动作类别名）区分。
     * 为 null 时前端自行回退展示 {@link #name}。
     */
    private String skillName;

    /**
     * 技能说明（资产档案 description 带入），可为 null
     */
    private String description;

    /**
     * 备注（资产档案 notes 带入），可为 null
     */
    private String notes;

    /**
     * 节点类型（平A / 重击 / 跳跃 / 闪避 / 技能 / 大招 / 声骸技能）。
     * <p>平A、重击、跳跃这类画面上无明显变化的节点，trigger 配 {@code DELAY}
     * 固定延时推进（不做按键监听）；技能/大招/闪避类节点用图标匹配正常推进。
     * <p>为 null 时视为普通技能节点（兼容旧轴文件）。
     */
    private ActionType actionType;

    /**
     * 图标文件名（预留）。
     * <p>对应 templates/ 下的图片，如 "skill_e.png"。
     * 为 null 时悬浮窗显示文字按键。
     */
    private String icon;

    /**
     * 就绪条件 —— 检测技能是否可用。
     * <p>当此条件满足时，悬浮窗显示该动作的提示（如高亮技能图标）。
     * <p>支持的检测方式：
     * <ul>
     *   <li>{@link ReadyType#ICON} — 图标模板匹配（支持多种策略，包括 ENHANCED 激发态）</li>
     * </ul>
     * <p>为 null 时认为始终就绪，直接显示提示。
     */
    private ReadyCondition ready;

    /**
     * 触发条件 —— 检测技能是否已使用。
     * <p>当此条件满足时，推进到下一个动作。
     * <p>支持的类型：
     * <ul>
     *   <li>{@link TriggerType#GONE} — 图标消失</li>
     *   <li>{@link TriggerType#ICON} — 图标出现</li>
     *   <li>{@link TriggerType#NEXT_READY} — 下一个角色/技能就绪</li>
     *   <li>{@link TriggerType#DELAY} — 延时触发</li>
     * </ul>
     * <p>为 null 时立即推进（用于无条件动作）。
     */
    private TriggerCondition trigger;
}
