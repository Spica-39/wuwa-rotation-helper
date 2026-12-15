package com.wuwa.vision.engine.model;

import lombok.*;
import lombok.experimental.Accessors;

/**
 * 编队中的一个角色定义。
 *
 * <p>用于轴文件的 {@code formation} 字段，描述队伍中的角色及其头像模板，
 * 引擎在执行轴前通过头像匹配验证实际编队是否一致。
 *
 * <pre>
 *   "formation": [
 *     { "characterName": "今汐", "portrait": "jinxi_portrait.png", "portraitMask": "jinxi_portrait_mask.png" },
 *     { "characterName": "散华", "portrait": "sanhua_portrait.png", "portraitMask": "sanhua_portrait_mask.png" },
 *     { "characterName": "维里奈", "portrait": "weilinai_portrait.png", "portraitMask": "weilinai_portrait_mask.png" }
 *   ]
 * </pre>
 */

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Accessors(chain = true)
public class CharacterFormation {

    /**
     * 角色名称，如 "今汐"
     */
    private String characterName;

    /**
     * 头像 BGR 图片文件名。
     * <p>对应 templates/ 下的图片，如 "jinxi_portrait.png"。
     */
    private String portrait;

    /**
     * 头像 mask 蒙版文件名，对应 templates/ 下的黑白遮罩图（如 "jinxi_portrait_mask.png"）。
     * <p>与 {@link #portrait} 配对使用，匹配时直接读取，不再从原图 alpha 计算。
     */
    private String portraitMask;
}
