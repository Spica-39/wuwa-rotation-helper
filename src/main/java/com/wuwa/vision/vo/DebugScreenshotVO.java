package com.wuwa.vision.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 调试截图响应 — {@code GET /api/debug/screenshot} 的返回值。
 *
 * <p>包含截图的元信息和保存路径，用于检查截图质量。
 * 出错时 {@link #error} 有值，其余字段为 null。
 *
 * <p>通过 {@link JsonInclude.Include#NON_NULL} 自动省略 null 字段。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DebugScreenshotVO {

    /**
     * 屏幕分辨率，如 "1920x1080"
     */
    private String screen;

    /**
     * 截取区域名称，如 "FULL", "SKILL_BAR"
     */
    private String region;

    /**
     * 截取区域的像素坐标和尺寸，如 "1920x80 @(0,920)"
     */
    private String bounds;

    /**
     * 截图保存的本地文件绝对路径
     */
    private String file;

    /**
     * 文件大小，格式化为 "xxx KB"
     */
    private String fileSize;

    /**
     * 错误信息（截屏或保存失败时），成功时为 null
     */
    private String error;
}
