package com.wuwa.vision.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 调试区域列表响应 — {@code GET /api/debug/regions} 的返回值。
 *
 * <p>列出所有可用的截取区域及其在当前屏幕分辨率下的像素坐标，
 * 方便调试时选择合适的 region 参数。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
public class DebugRegionsVO {

    /**
     * 屏幕分辨率，如 "1920x1080"
     */
    private String screen;

    /**
     * 所有可用区域的信息列表
     */
    private List<RegionInfo> regions;

    /**
     * 单个截取区域信息。
     */
    @Data
    @Accessors(chain = true)
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RegionInfo {

        /**
         * 区域名称，如 "FULL", "SKILL_BAR", "CHAR_STATUS", "CHAR_SWITCH"
         */
        private String name;

        /**
         * 区域像素坐标和尺寸，如 "1920x80 @(0,920)"
         */
        private String bounds;

        /**
         * 当前生效来源："AUTO"（自动计算）或 "OVERRIDE"（用户覆盖 config/capture-regions.json）
         */
        private String source;
    }
}
