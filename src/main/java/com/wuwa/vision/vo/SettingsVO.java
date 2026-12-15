package com.wuwa.vision.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Map;

/**
 * 当前设置 VO（GET /api/settings 响应）。
 *
 * <p>返回内存中正在生效的值（即最近一次保存/启动加载的结果），
 * 以及两个外部 JSON 配置文件的路径与生成状态。
 *
 * <pre>
 *   {
 *     "overlay":              {"xOffset": 0.65, "yOffset": 0.75, "opacity": 0.85},
 *     "recognition":          {"threshold": 0.78, "earlyExit": 0.8},
 *     "strategies":           {"whiteMask": 0.78, "colorMask": 0.74, ...},
 *     "overlayConfigFile":    "D:\\...\\config\\overlay-settings.json",
 *     "overlayConfigFileExists": true,
 *     "matchConfigFile":      "D:\\...\\config\\match-settings.json",
 *     "matchConfigFileExists": true
 *   }
 * </pre>
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SettingsVO {

    /**
     * 悬浮窗设置（config/overlay-settings.json）。
     */
    private Overlay overlay;

    /**
     * 识别设置（config/match-settings.json 的 threshold / early-exit）。
     */
    private Recognition recognition;

    /**
     * 多尺度匹配参数（config/match-settings.json 的 multi-scale.*）。
     */
    private MultiScale multiScale;

    /**
     * 分策略置信度阈值（config/match-settings.json 的 strategies.*，键为驼峰策略名）。
     */
    private Map<String, Double> strategies;

    /**
     * 悬浮窗设置文件绝对路径。
     */
    private String overlayConfigFile;

    /**
     * 悬浮窗设置文件是否已生成（未生成时以 jar 内默认配置为准）。
     */
    private Boolean overlayConfigFileExists;

    /**
     * 识别设置文件绝对路径。
     */
    private String matchConfigFile;

    /**
     * 识别设置文件是否已生成（未生成时以 jar 内默认配置为准）。
     */
    private Boolean matchConfigFileExists;

    @Data
    @Accessors(chain = true)
    @NoArgsConstructor
    public static class Overlay {
        /**
         * 窗口左边缘距屏幕左边缘比例 0~1（左上角锚点；@JsonProperty 防 Jackson 把 XOffset 猜成 xoffset）
         */
        @com.fasterxml.jackson.annotation.JsonProperty("xOffset")
        private Double xOffset;
        /**
         * 窗口上边缘距屏幕上边缘比例 0~1（左上角锚点）
         */
        @com.fasterxml.jackson.annotation.JsonProperty("yOffset")
        private Double yOffset;
        /**
         * 整体不透明度 0.0~1.0
         */
        private Double opacity;
    }

    @Data
    @Accessors(chain = true)
    @NoArgsConstructor
    public static class Recognition {
        /**
         * 兜底置信度阈值
         */
        private Double threshold;
        /**
         * 多尺度早停阈值（0=关闭）
         */
        private Double earlyExit;
    }

    @Data
    @Accessors(chain = true)
    @NoArgsConstructor
    public static class MultiScale {
        /**
         * WHITE_MASK 策略（技能图标）的多尺度参数
         */
        private Profile whiteMask;
        /**
         * COLOR_MASK 策略（头像）的多尺度参数
         */
        private Profile colorMask;
        /**
         * 声骸模板的多尺度参数（匹配链路按模板类型区分后启用）
         */
        private Profile echo;

        /**
         * 单组多尺度参数
         */
        @Data
        @Accessors(chain = true)
        @NoArgsConstructor
        public static class Profile {
            /**
             * 最小缩放比例
             */
            private Double minScale;
            /**
             * 最大缩放比例
             */
            private Double maxScale;
            /**
             * 缩放步长（必须 > 0）
             */
            private Double scaleStep;
        }
    }
}
