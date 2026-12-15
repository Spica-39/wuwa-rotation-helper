package com.wuwa.vision.asset.vo;

import com.wuwa.vision.asset.model.ImageAssetMeta;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * 图片资源视图 — 资源管理页面的图片条目响应。
 *
 * <p>在 {@link ImageAssetMeta} 基础上追加可直接访问的图片 URL
 * （{@code /api/assets/image?path=...}），页面用它显示缩略图。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
public class AssetVO {

    /**
     * 图片资源唯一 id
     */
    private String id;

    /**
     * 资源类型（PORTRAIT / SKILL / HEAVY_ATTACK / DODGE / ULT）
     */
    private String kind;

    /**
     * 资源类型中文名
     */
    private String kindName;

    /**
     * 中文显示名
     */
    private String nameCn;

    /**
     * 图片介绍（这张图是什么）
     */
    private String description;

    /**
     * 关联技能按键（E / Q / R / A 等）
     */
    private String skillKey;

    /**
     * BGR 处理图相对路径（技能 _white / 头像 _BGR）
     */
    private String bgrFilePath;

    /**
     * 蒙版相对路径
     */
    private String maskFilePath;

    /**
     * 原文件相对路径（不带 _white / _BGR / _mask 后缀），可空
     */
    private String originFilePath;

    /**
     * 默认识别区域
     */
    private String defaultRegion;

    /**
     * 默认识别区域中文名
     */
    private String defaultRegionName;

    /**
     * 推荐匹配策略
     */
    private String strategy;

    /**
     * 推荐匹配策略中文名
     */
    private String strategyName;

    /**
     * 推荐置信度阈值
     */
    private Double confidenceThreshold;

    /**
     * 是否多尺度匹配
     */
    private Boolean multiScale;

    /**
     * 适配游戏版本
     */
    private String gameVersion;

    /**
     * 备注（使用注意事项）
     */
    private String notes;

    /**
     * 处理图（bgrFilePath：_white / _BGR）访问 URL
     */
    private String imageUrl;

    /**
     * 蒙版访问 URL（未配置蒙版为 null）
     */
    private String maskUrl;

    /**
     * 原文件访问 URL（未配置原文件为 null）
     */
    private String orginImageUrl;

    public static AssetVO of(ImageAssetMeta asset) {
        return new AssetVO()
                .setId(asset.getId())
                .setKind(asset.getKind() == null ? null : asset.getKind().name())
                .setKindName(asset.getKind() == null ? null : asset.getKind().displayName)
                .setNameCn(asset.getNameCn())
                .setDescription(asset.getDescription())
                .setSkillKey(asset.getSkillKey())
                .setBgrFilePath(asset.getBgrFilePath())
                .setMaskFilePath(asset.getMaskFilePath())
                .setOriginFilePath(asset.getOriginFilePath())
                .setDefaultRegion(asset.getDefaultRegion() == null ? null : asset.getDefaultRegion().name())
                .setDefaultRegionName(asset.getDefaultRegion() == null ? null : asset.getDefaultRegion().getDisplayName())
                .setStrategy(asset.getMatch() == null || asset.getMatch().getStrategy() == null
                        ? null : asset.getMatch().getStrategy().name())
                .setStrategyName(asset.getMatch() == null || asset.getMatch().getStrategy() == null
                        ? null : asset.getMatch().getStrategy().displayName)
                .setConfidenceThreshold(asset.getMatch() == null ? null : asset.getMatch().getConfidenceThreshold())
                .setMultiScale(asset.getMatch() == null ? null : asset.getMatch().getMultiScale())
                .setGameVersion(asset.getGameVersion())
                .setNotes(asset.getNotes())
                .setImageUrl(imageUrl(asset.getBgrFilePath()))
                .setMaskUrl(imageUrl(asset.getMaskFilePath()))
                .setOrginImageUrl(imageUrl(asset.getOriginFilePath()));
    }

    /**
     * 相对路径 → 图片访问 URL（URL 编码，支持中文/空格路径）
     */
    private static String imageUrl(String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) {
            return null;
        }
        try {
            return "/api/assets/image?path=" + URLEncoder.encode(relativePath, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }
}
