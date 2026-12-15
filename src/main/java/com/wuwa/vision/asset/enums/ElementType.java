package com.wuwa.vision.asset.enums;

/**
 * 鸣潮角色属性（元素）枚举。
 *
 * <p>写在角色档案 JSON 的 {@code element} 字段，如 {@code "LIGHT"}。
 * 属性是封闭集合（游戏六大属性），新增属性需同步更新本枚举。
 */
public enum ElementType {

    /**
     * 衍射
     */
    LIGHT("衍射"),

    /**
     * 气动
     */
    WIND("气动"),

    /**
     * 冷凝
     */
    ICE("冷凝"),

    /**
     * 热熔
     */
    FIRE("热熔"),

    /**
     * 导电
     */
    THUNDER("导电"),

    /**
     * 湮灭
     */
    DARK("湮灭");

    /**
     * 属性中文显示名。
     */
    public final String displayName;

    ElementType(String displayName) {
        this.displayName = displayName;
    }

    /**
     * 从字符串解析属性，大小写不敏感。未知字符串返回 null。
     */
    public static ElementType fromString(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
