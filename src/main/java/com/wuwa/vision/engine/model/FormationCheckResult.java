package com.wuwa.vision.engine.model;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 编队检查结果。
 *
 * <p>引擎在执行轴前进行编队校验，通过视觉识别屏幕上的角色头像
 * 来验证实际编队是否与轴定义的 {@code formation} 一致。
 */
@Data
public class FormationCheckResult {

    /**
     * 检查是否通过
     */
    private boolean passed;

    /**
     * 描述信息（用于日志和 overlay 显示）
     */
    private String message;

    /**
     * 检测到的角色列表（从上到下排列）
     */
    private List<CharacterPosition> detectedCharacters = new ArrayList<>();

    /**
     * 当前出战角色名
     */
    private String activeCharacterName;

    /**
     * 便捷方法：检查是否通过且已识别出战角色
     */
    public boolean isActiveCharacterReady() {
        return passed && activeCharacterName != null;
    }

    /**
     * 检测到的角色位置信息。
     */
    @Data
    public static class CharacterPosition {

        /**
         * 编队中的顺序（从 1 开始，与传入的 formation 顺序一致）
         */
        private int order;

        /**
         * 匹配到的角色名（来自 CharacterFormation.characterName）
         */
        private String characterName;

        /**
         * 头像模板路径（来自 CharacterFormation.portrait）
         */
        private String portraitTemplate;

        /**
         * 匹配位置 Y 坐标（相对于截取区域），未匹配时为 -1
         */
        private int positionY;

        /**
         * 匹配位置 X 坐标（相对于截取区域），未匹配时为 -1
         */
        private int positionX;

        /**
         * 头像模板宽度（匹配时的缩放后尺寸），未匹配时为 0
         */
        private int width;

        /**
         * 头像模板高度（匹配时的缩放后尺寸），未匹配时为 0
         */
        private int height;

        /**
         * 是否当前出战角色
         */
        private boolean active;

        public CharacterPosition(int order, String characterName, String portraitTemplate,
                                 int x, int y, int w, int h, boolean active) {
            this.order = order;
            this.characterName = characterName;
            this.portraitTemplate = portraitTemplate;
            this.positionX = x;
            this.positionY = y;
            this.width = w;
            this.height = h;
            this.active = active;
        }
    }
}
