package com.wuwa.vision.asset.enums;

/**
 * 图片资源类型枚举。
 *
 * <p>描述一张模板图在识别流程中承担的角色，写在角色档案 JSON 的
 * {@code kind} 字段。类型是封闭集合，新增类型需同步更新本枚举
 * （以及生成编辑提示用的 JSON Schema）。
 */
public enum AssetKind {

    /**
     * 角色头像：用于出战确认、编队校验
     */
    PORTRAIT("头像"),

    /**
     * 技能图标（共鸣技能 / 声骸技能等）
     */
    SKILL("技能"),

    /**
     * 攻击（鼠标左键）图标 —— 图标形态与识别逻辑同 SKILL，仅做类型区分
     */
    ATTACK("攻击"),

    /**
     * 重击（蓄力攻击）图标 —— 图标形态与识别逻辑同 SKILL，仅做类型区分
     */
    HEAVY_ATTACK("重击"),

    /**
     * 闪避（鼠标右键）图标 —— 图标形态与识别逻辑同 SKILL，仅做类型区分
     */
    DODGE("闪避"),

    /**
     * 跳跃（空格）图标 —— 图标形态与识别逻辑同 SKILL，仅做类型区分
     */
    JUMP("跳跃"),

    /**
     * 大招（共鸣解放）图标
     */
    ULT("大招");

    /**
     * 类型中文显示名，用于日志与界面显示。
     */
    public final String displayName;

    AssetKind(String displayName) {
        this.displayName = displayName;
    }

    /**
     * 从字符串解析类型，大小写不敏感。未知字符串返回 null。
     */
    public static AssetKind fromString(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
