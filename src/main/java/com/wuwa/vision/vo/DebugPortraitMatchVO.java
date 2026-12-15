package com.wuwa.vision.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 头像匹配调试响应 — {@code POST /api/debug/test-portrait-match} 的返回值。
 *
 * <p>传入 CHAR_SWITCH 截图和本地头像模板，返回匹配结果和出战角色判定。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DebugPortraitMatchVO {

    /**
     * 匹配置信度，格式化为 4 位小数，如 "0.8523"
     */
    private String confidence;

    /**
     * 匹配使用的缩放比例，如 "0.85"
     */
    private String scale;

    /**
     * 匹配到的坐标位置（相对截图），如 "120, 45"
     */
    private String position;

    /**
     * 匹配到的头像在缩放后的尺寸，如 "48x48"
     */
    private String scaledSize;

    /**
     * 是否通过置信度阈值
     */
    private Boolean matched;

    /**
     * 切换按钮区域的白色像素占比，如 "23.5%"
     */
    private String whiteRatio;

    /**
     * 是否为当前出战角色（白色占比低 = 出战）
     */
    private Boolean active;

    /**
     * 出战判定阈值说明
     */
    private String activeRule;

    /**
     * 错误信息
     */
    private String error;
}