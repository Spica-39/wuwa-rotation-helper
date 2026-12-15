package com.wuwa.vision.asset.vo;

import com.wuwa.vision.asset.model.CharacterMeta;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 角色详情视图 — {@code GET /api/assets/characters/{id}} 的响应。
 *
 * <p>角色元信息 + 全部图片资源（技能、头像……）的完整档案，
 * 每个资源带原图/蒙版访问 URL。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
public class CharacterDetailVO {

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
     * 头像预览 URL
     */
    private String portraitUrl;

    /**
     * 头像蒙版预览 URL（档案未配 maskFilePath 时为 null）
     */
    private String portraitMaskUrl;

    /**
     * 全部图片资源档案
     */
    private List<AssetVO> assets;

    /**
     * 头像档案（默认皮肤 + 全部时装），顺序与 character.json 一致、首个为默认皮肤。
     *
     * <p>用于轴编辑器「切换头像」：每条都能直接取到处理图 / 原图 / 蒙版 URL。
     */
    private List<AssetVO> portraits;

    public static CharacterDetailVO of(CharacterMeta meta) {
        List<AssetVO> allAssets = meta.getAssets().stream()
                .map(AssetVO::of)
                .collect(Collectors.toList());
        List<AssetVO> portraits = allAssets.stream()
                .filter(a -> "PORTRAIT".equals(a.getKind()))
                .collect(Collectors.toList());
        AssetVO portrait = portraits.isEmpty() ? null : portraits.get(0);
        // assets 档案不含头像，头像单独通过 portraits / portraitUrl 暴露
        List<AssetVO> assetVOs = allAssets.stream()
                .filter(a -> !"PORTRAIT".equals(a.getKind()))
                .collect(Collectors.toList());
        return new CharacterDetailVO()
                .setId(meta.getId())
                .setNameCn(meta.getNameCn())
                .setNameEn(meta.getNameEn())
                .setElement(meta.getElement() == null ? null : meta.getElement().name())
                .setElementName(meta.getElement() == null ? null : meta.getElement().displayName)
                .setPortraitUrl(portrait == null ? null : portrait.getImageUrl())
                .setPortraitMaskUrl(portrait == null ? null : portrait.getMaskUrl())
                .setAssets(assetVOs)
                .setPortraits(portraits);
    }
}
