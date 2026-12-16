package com.wuwa.vision.asset.model;

import com.wuwa.vision.asset.enums.ElementType;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 单个角色的完整档案（meta/characters/ 下的角色同名 JSON）。
 *
 * <p>一个角色 = 一个文件夹 + 一份档案 JSON，档案里维护该角色全部
 * 图片资源（头像、技能图标……）的映射信息。
 *
 * <pre>
 *   {
 *     "id": "jinxi",
 *     "nameCn": "今汐",
 *     "nameEn": "Jinxi",
 *     "element": "SPECTRO",
 *     "assets": [ ... ]
 *   }
 * </pre>
 */
@Data
public class CharacterMeta {

    /**
     * 角色唯一标识（与角色文件夹名一致）。
     */
    private String id;

    /**
     * 中文名。
     */
    private String nameCn;

    /**
     * 英文名。
     */
    private String nameEn;

    /**
     * 角色属性（衍射 / 气动 / 冷凝 / 热熔 / 导电 / 湮灭）。
     */
    private ElementType element;

    /**
     * 该角色的全部图片资源档案。
     */
    private List<ImageAssetMeta> assets = new ArrayList<>();
}
