package com.wuwa.vision.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 调试匹配响应 — {@code GET /api/debug/match} 的返回值。
 *
 * <p>包含截屏结果和模板匹配结果的可视化信息，
 * 用于调试图像识别参数（阈值、缩放、区域选择）。
 * 匹配失败时 {@link #match} 为 null，{@link #matchError} 有值。
 *
 * <p>通过 {@link JsonInclude.Include#NON_NULL} 自动省略 null 字段。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DebugMatchVO {

    /**
     * 屏幕分辨率，如 "1920x1080"
     */
    private String screen;

    /**
     * 截取区域名称及像素尺寸，如 "SKILL_BAR → 1920x80"
     */
    private String region;

    /**
     * 实际截图尺寸，如 "1920x80"
     */
    private String captured;

    /**
     * 截图保存的本地文件绝对路径
     */
    private String screenshotFile;

    /**
     * 截图保存失败时的异常信息，成功时为 null
     */
    private String screenshotError;

    /**
     * 匹配结果详情，匹配成功时有值
     */
    private MatchInfoVO match;

    /**
     * 匹配失败时的错误描述，成功时为 null
     */
    private String matchError;

    /**
     * 匹配结果详情。
     */
    @Data
    @Accessors(chain = true)
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MatchInfoVO {

        /**
         * 匹配置信度，格式化为 4 位小数，如 "0.8523"
         */
        private String confidence;

        /**
         * 匹配使用的缩放比例，如 "1.00"（原始大小）
         */
        private String scale;

        /**
         * 匹配到的坐标位置，如 "320, 45"
         */
        private String position;

        /**
         * 是否通过阈值检测，"YES ✓" 或 "NO ✗"
         */
        private String passed;
    }
}
