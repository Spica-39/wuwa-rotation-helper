package com.wuwa.vision.engine.enums;

/**
 * 触发器类型枚举。
 * <p>
 * 每个步骤通过触发器来判断"何时进入下一步"。
 */
public enum TriggerType {

    /**
     * 图像模板匹配 —— 当画面某区域匹配到指定图标时触发。
     * <p>param: "file" → 模板 BGR 文件名, "mask" → 模板蒙版文件名, "region" → 截图区域描述
     */
    ICON,

    /**
     * 图标消失 —— 当画面某区域不再匹配指定图标时触发。
     * <p>用于检测技能使用后图标消失的场景。
     * <p>param: "file" → 模板 BGR 文件名, "mask" → 模板蒙版文件名, "region" → 截图区域描述
     */
    GONE,

    /**
     * 下一个节点就绪 —— 检测下一个角色/技能是否已就绪。
     * <p>用于切人场景：检测到下一个角色头像出现，表示切换完成。
     * <p>param: "nextCharacter" → 下一个角色名
     */
    NEXT_READY,

    /**
     * 固定延时 —— 等待指定毫秒数后自动触发。
     * <p>param: "ms" → 毫秒数
     */
    DELAY,

    /**
     * @deprecated 手动按键确认已废弃，请使用 {@link #ICON} 或 {@link #DELAY} 替代。
     * <p>保留此枚举值仅为兼容旧轴文件，引擎会将其降级为 DELAY(800ms)。
     * <p>param: "key" → 确认键（不再生效）
     */
    @Deprecated
    KEY_PRESS,

    /**
     * 能量 / 协奏能量检测 —— 通过 OCR / 颜色比例判断能量条是否充满。
     * <p>param: "character" → 角色名, "threshold" → 能量百分比阈值
     */
    ENERGY
}
