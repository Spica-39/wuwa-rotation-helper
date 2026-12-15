package com.wuwa.vision.engine.enums;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * 角色入场方式枚举。
 *
 * <p>写在轴 JSON 角色节点（characterSequences 元素）的 {@code enterMode} 字段，
 * 描述该角色如何切入战场。悬浮窗据此给角色卡片着色，作为入场方式的视觉提示。
 *
 * <p>为 null 时视为 {@link #NORMAL}（兼容未配置该字段的旧轴文件）。
 *
 * <pre>
 *   "characterName": "散华",
 *   "enterKey": "2",
 *   "enterMode": "INTRO"
 * </pre>
 */
public enum EnterMode {

    /**
     * 变奏入场（通过变奏技能切入）
     */
    INTRO("变奏入场"),

    /**
     * 普通入场（直接切人入场）
     */
    NORMAL("普通入场");

    /**
     * 中文显示名，用于日志与悬浮窗显示。
     */
    public final String displayName;

    EnterMode(String displayName) {
        this.displayName = displayName;
    }

    /**
     * 从字符串解析，大小写不敏感。空串返回 null，未知取值也返回 null
     * （宽松解析：入场方式仅作显示提示，不值得因拼写问题让整个轴加载失败）。
     */
    @JsonCreator
    public static EnterMode fromString(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
