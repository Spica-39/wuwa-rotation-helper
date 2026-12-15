package com.wuwa.vision.engine.enums;

/**
 * 就绪检测类型枚举。
 *
 * <p>用于检测技能是否可用（ready 状态）。
 */
public enum ReadyType {

    /**
     * 图像模板匹配 —— 当画面某区域匹配到指定图标时，认为技能就绪。
     *
     * <p>支持多种策略（strategy）：
     * <ul>
     *   <li>COLOR / COLOR_MASK — 颜色匹配</li>
     *   <li>WHITE_MASK — 白色遮罩匹配</li>
     *   <li>EDGE — 边缘匹配</li>
     *   <li>ENHANCED / SUPER_ENHANCED — 激发态匹配（需配合 excitedColor 参数）</li>
     * </ul>
     *
     * <p>params:
     * <ul>
     *   <li>"file" → 模板 BGR 文件名</li>
     *   <li>"mask" → 模板蒙版文件名</li>
     *   <li>"region" → 截图区域描述</li>
     *   <li>"strategy" → 匹配策略</li>
     *   <li>"excitedColor" → 激发态颜色（ExcitedColor 枚举名，仅 ENHANCED 策略需要）</li>
     * </ul>
     */
    ICON
}
