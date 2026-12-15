package com.wuwa.vision.asset.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.wuwa.vision.asset.enums.AssetKind;
import com.wuwa.vision.capture.CaptureRegion;
import lombok.Data;

/**
 * 单张图片资源的完整档案。
 *
 * <p>角色档案 JSON 中 {@code assets} 数组的一个元素，描述一张模板图的
 * 文件位置、蒙版、推荐匹配参数等全部信息。
 *
 * <pre>
 *   {
 *     "id": "jinxi_e_ready",
 *     "kind": "SKILL",
 *     "nameCn": "韶光印记-就绪",
 *     "skillKey": "E",
 *     "bgrFilePath": "characters/jinxi/skillIcon/jinxi_e_ready_white.png",
 *     "maskFilePath": "characters/jinxi/skillIcon/jinxi_e_ready_mask.png",
 *     "originFilePath": "characters/jinxi/skillIcon/jinxi_e_ready.png",
 *     "defaultRegion": "SKILL_BAR",
 *     "match": { "strategy": "COLOR_MASK", "confidenceThreshold": 0.75 },
 *     "gameVersion": "2.4",
 *     "notes": "就绪图标带元素光效，用 COLOR_MASK"
 *   }
 * </pre>
 *
 * <p>{@code bgrFilePath} / {@code maskFilePath} / {@code originFilePath} 都是相对于资源根目录
 * （templates/）的路径：{@code bgrFilePath} 指处理图、{@code maskFilePath} 指蒙版、
 * {@code originFilePath} 指原文件。
 */
@Data
public class ImageAssetMeta {

    /**
     * 图片资源唯一标识（全角色范围唯一），轴文件通过它引用这张图。
     */
    private String id;

    /**
     * 资源类型（头像 / 技能就绪 / 大招就绪……）。
     */
    private AssetKind kind;

    /**
     * 中文显示名。
     */
    private String nameCn;

    /**
     * 图片介绍（这张图是什么，如"出战确认用的头像模板"）。
     */
    private String description;

    /**
     * 关联的技能按键（E / Q / R / A 等），仅技能类资源有。
     */
    private String skillKey;

    /**
     * BGR 处理图文件路径（相对资源根目录，如 characters/jinxi/jinxi_head_white.png）。
     * 技能图为 {@code *_white.png}，头像图为 {@code *_BGR.png}，运行时按它做匹配。
     */
    private String bgrFilePath;

    /**
     * 蒙版文件路径（相对资源根目录）。可空——无蒙版的纯色/边缘匹配模板不需要。
     */
    private String maskFilePath;

    /**
     * 原图文件路径（相对资源根目录，如 characters/jinxi/jinxi_head.png）。
     *
     * <p>离线处理时由 {@code TemplateAssetProcessor} 按原名复制过来的原始 PNG，
     * 不带 {@code _white} / {@code _BGR} / {@code _mask} 后缀，只用于展示，
     * 不参与匹配。可空——老档案没有该字段。</p>
     */
    private String originFilePath;

    /**
     * 默认识别区域（SKILL_BAR / CHAR_SWITCH 等）。
     */
    private CaptureRegion defaultRegion;

    /**
     * 推荐匹配参数。可空——为空时用全局默认。
     */
    private MatchParams match;

    /**
     * 适配的游戏版本号。
     */
    private String gameVersion;

    /**
     * 备注（选图理由、匹配注意事项等使用上的提醒）。
     */
    private String notes;

    /**
     * 所属角色 id。加载档案时由服务填充，不来自 JSON。
     */
    @JsonIgnore
    private String characterId;
}
