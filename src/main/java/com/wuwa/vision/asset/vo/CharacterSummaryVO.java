package com.wuwa.vision.asset.vo;

import com.wuwa.vision.asset.model.CharacterMeta;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 角色摘要视图 — {@code GET /api/assets/characters} 列表项的响应。
 *
 * <p>仅包含角色元信息和统计数，完整图片清单通过
 * {@code GET /api/assets/characters/{id}} 获取。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
public class CharacterSummaryVO {

    /**
     * 角色 id
     */
    private String id;

    /**
     * 中文名
     */
    private String nameCn;

    /**
     * 英文名
     */
    private String nameEn;

    /**
     * 属性
     */
    private String element;

    /**
     * 属性中文名
     */
    private String elementName;

    /**
     * 图片资源总数
     */
    private int assetCount;

    /**
     * 技能类图片数（SKILL_* / HEAVY_ATTACK_* / DODGE_* / ULT_*）
     */
    private int skillCount;

    /**
     * 头像预览 URL（无头像资源为 null）
     */
    private String portraitUrl;

    /**
     * 头像原图预览 URL（档案未配 originFilePath 时为 null）
     */
    private String portraitOriginUrl;

    /**
     * 头像蒙版预览 URL（档案未配 maskFilePath 时为 null）
     */
    private String portraitMaskUrl;

    /**
     * 头像套数（默认皮肤 + 时装），>1 表示可切换头像
     */
    private int portraitCount;

    public static CharacterSummaryVO of(CharacterMeta meta, String portraitUrl,
                                        String portraitOriginUrl, String portraitMaskUrl,
                                        int portraitCount,
                                        int assetCount, int skillCount) {
        return new CharacterSummaryVO()
                .setId(meta.getId())
                .setNameCn(meta.getNameCn())
                .setNameEn(meta.getNameEn())
                .setElement(meta.getElement() == null ? null : meta.getElement().name())
                .setElementName(meta.getElement() == null ? null : meta.getElement().displayName)
                .setAssetCount(assetCount)
                .setSkillCount(skillCount)
                .setPortraitUrl(portraitUrl)
                .setPortraitOriginUrl(portraitOriginUrl)
                .setPortraitMaskUrl(portraitMaskUrl)
                .setPortraitCount(portraitCount);
    }
}
