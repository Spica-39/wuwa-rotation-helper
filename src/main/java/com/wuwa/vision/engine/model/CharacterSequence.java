package com.wuwa.vision.engine.model;

import com.wuwa.vision.engine.enums.EnterMode;
import lombok.Data;

import java.util.List;

/**
 * 一个角色在轴中的完整动作序列。
 *
 * <p>描述了某个角色入场后按顺序执行的连招动作。
 * 所有动作完成后自动推进到下一个角色。
 *
 * <pre>
 *   "characterName": "今汐",
 *   "enterKey": "1",
 *   "actions": [ { "key": "E", ... }, { "key": "A", ... }, { "key": "R", ... } ]
 * </pre>
 */
@Data
public class CharacterSequence {

    /**
     * 角色名称，如 "今汐"
     */
    private String characterName;

    /**
     * 入场按键，即切到这个角色的快捷键，如 "1"
     */
    private String enterKey;

    /**
     * 入场方式：变奏入场（{@link EnterMode#INTRO}）或普通入场（{@link EnterMode#NORMAL}）。
     * <p>仅作悬浮窗配色提示（角色卡片按方式着色），不影响引擎执行逻辑。
     * <p>为 null 时视为普通入场（兼容旧轴文件）。
     */
    private EnterMode enterMode;

    /**
     * 入场确认触发器。
     * <p>用于确认角色已切换完成。引擎在进入此角色时会先等待
     * 此触发器满足（如检测到角色头像出现在技能栏），再开始执行动作。
     * <p>所有角色（包括第一个）都应设置此字段，以确保当前出战角色正确。
     * <p>参数示例：{@code {"type":"ICON", "file":"sanhua_portrait.png", "mask":"sanhua_portrait_mask.png", "region":"skill_bar"}}
     */
    private TriggerCondition enterTrigger;

    /**
     * 角色头像 BGR 图片文件名（识别匹配用）。
     * <p>对应 templates/ 下的处理图，如 "jinxi_head_BGR.png"。
     * <p>悬浮窗显示时自动找同目录原图（去掉 {@code _BGR} 后缀），原图缺失才回退这张 BGR 图；
     * 为 null 时悬浮窗显示文字名称。
     */
    private String portrait;

    /**
     * 角色头像 mask 蒙版文件名，对应 templates/ 下的黑白遮罩图（如 "jinxi_portrait_mask.png"）。
     * <p>与 {@link #portrait} 配对使用，匹配时直接读取，不再从原图 alpha 计算。
     */
    private String portraitMask;

    /**
     * 该角色的连招动作序列，按执行顺序排列
     */
    private List<CharacterAction> actions;
}
