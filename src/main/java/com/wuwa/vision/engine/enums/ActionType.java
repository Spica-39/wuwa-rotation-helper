package com.wuwa.vision.engine.enums;

/**
 * 轴节点类型枚举。
 *
 * <p>描述一个动作节点的玩法分类，写在轴 JSON 的 {@code actionType} 字段。
 *
 * <p>其中 {@link #BASIC_ATTACK}（平A）、{@link #HEAVY_ATTACK}（重击）、
 * {@link #JUMP}（跳跃）和 {@link #CUSTOM}（自定义）在游戏画面上<b>没有明显变化</b>，
 * 无法用图标匹配确认是否做完，trigger 请配 {@code DELAY} 固定延时推进——
 * 不做按键监听，避免反作弊检测风险。
 *
 * <p>{@link #DODGE}（闪避）虽然也是瞬时动作，但画面<b>有图标可识别</b>，
 * 处理方式与 {@link #SKILL} 相同：ready / trigger 走 {@code ICON} / {@code GONE}
 * 图标匹配，只有 {@code actionType} 不同。
 */
public enum ActionType {

    /**
     * 平A（普通攻击连点）：画面无明显变化，用 DELAY 推进
     */
    BASIC_ATTACK("平A"),

    /**
     * 重击（蓄力攻击）：长按攻击键，画面无明显变化，用 DELAY 推进
     */
    HEAVY_ATTACK("重击"),

    /**
     * 跳跃（空格）：画面无图标可检测，用 DELAY 推进
     */
    JUMP("跳跃"),

    /**
     * 闪避（鼠标右键）：图标识别方式同 {@link #SKILL}，
     * ready / trigger 走 ICON / GONE 视觉检测，不做固定延时。
     */
    DODGE("闪避"),

    /**
     * 共鸣技能
     */
    SKILL("技能"),

    /**
     * 大招（共鸣解放）
     */
    ULT("大招"),

    /**
     * 声骸技能
     */
    ECHO("声骸"),

    /**
     * 自定义通用动作：技能名与按键由用户在轴编辑器里填写，
     * 画面无可检测变化，用 DELAY 推进。
     */
    CUSTOM("自定义");

    /**
     * 类型中文显示名，用于日志与悬浮窗显示。
     */
    public final String displayName;

    ActionType(String displayName) {
        this.displayName = displayName;
    }

    /**
     * 从字符串解析类型，大小写不敏感。未知字符串返回 null。
     */
    public static ActionType fromString(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
