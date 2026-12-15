package com.wuwa.vision.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.wuwa.vision.config.model.RegionConfigInfo;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 截取区域设置响应 — {@code GET /api/settings/regions} 的返回值。
 *
 * <p>列出全部区域（含 {@code FULL_SCREEN}）的当前生效边界、来源
 * （AUTO=自动计算 / OVERRIDE=用户覆盖）及覆盖详情。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RegionSettingsVO {

    /**
     * 屏幕分辨率，如 "1920x1080"。
     */
    private String screen;

    /**
     * 覆盖配置文件绝对路径。
     */
    private String configFile;

    /**
     * 全部区域信息（按枚举声明序）。
     */
    private List<RegionInfo> regions;

    /**
     * 单个区域信息。
     */
    @Data
    @Accessors(chain = true)
    @NoArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RegionInfo {

        /**
         * 区域键（枚举名），如 "SKILL_BAR"。
         */
        private String key;

        /**
         * 中文显示名，如 "技能栏"。
         */
        private String displayName;

        /**
         * 是否支持手动覆盖（FULL_SCREEN 为 false）。
         */
        private Boolean overridable;

        /**
         * 当前生效来源："AUTO" 或 "OVERRIDE"。
         */
        private String source;

        /**
         * 当前生效边界（按屏幕尺寸现算的像素矩形）。
         */
        private Rect effective;

        /**
         * 文件覆盖值（x/y/w/h 0~1 比例）；文件里没有该区域时为 null，JSON 省略。
         */
        private RegionConfigInfo override;
    }

    /**
     * 像素矩形。
     */
    @Data
    @Accessors(chain = true)
    @NoArgsConstructor
    public static class Rect {
        /**
         * 左上角X
         */
        private Integer x;
        /**
         * 左上角Y
         */
        private Integer y;
        /**
         * 宽
         */
        private Integer w;
        /**
         * 高
         */
        private Integer h;
    }
}
